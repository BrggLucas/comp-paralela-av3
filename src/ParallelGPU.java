import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.jocl.CL;
import org.jocl.CLException;
import org.jocl.Pointer;
import org.jocl.Sizeof;
import org.jocl.cl_command_queue;
import org.jocl.cl_context;
import org.jocl.cl_context_properties;
import org.jocl.cl_device_id;
import org.jocl.cl_kernel;
import org.jocl.cl_mem;
import org.jocl.cl_platform_id;
import org.jocl.cl_program;

import static org.jocl.CL.*;

/** Contagem OpenCL. A indisponibilidade de GPU é tratada pelo Main sem impedir a CPU. */
public final class ParallelGPU implements AutoCloseable {
    private final cl_context contexto;
    private final cl_command_queue fila;
    private final cl_device_id dispositivo;
    private final cl_program programa;
    private final cl_kernel kernel;
    private final int tamanhoLocal;
    private final String nomeDispositivo;

    public ParallelGPU(int tamanhoLocalSolicitado) {
        CL.setExceptionsEnabled(true);
        cl_platform_id plataforma = encontrarPlataformaComGpu();
        dispositivo = encontrarGpu(plataforma);
        tamanhoLocal = (int) Math.min(Math.max(1, tamanhoLocalSolicitado),
            informacaoLong(dispositivo, CL_DEVICE_MAX_WORK_GROUP_SIZE));
        nomeDispositivo = informacaoTexto(dispositivo, CL_DEVICE_NAME);

        cl_context_properties propriedades = new cl_context_properties();
        propriedades.addProperty(CL_CONTEXT_PLATFORM, plataforma);
        int[] erro = new int[1];
        contexto = clCreateContext(propriedades, 1, new cl_device_id[] {dispositivo}, null, null, erro);
        fila = clCreateCommandQueue(contexto, dispositivo, 0, erro);

        String fonte;
        try {
            fonte = Files.readString(Path.of("src", "count_words.cl"), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new RuntimeException("Não foi possível ler src/count_words.cl.", e);
        }
        programa = clCreateProgramWithSource(contexto, 1, new String[] {fonte}, null, erro);
        try {
            clBuildProgram(programa, 0, null, null, null, null);
        } catch (CLException e) {
            throw new RuntimeException("Falha ao compilar o kernel OpenCL:\n" + logCompilacao(), e);
        }
        kernel = clCreateKernel(programa, "count_words", erro);
    }

    public int contar(Main.DadosTexto dados) {
        cl_mem palavras = null;
        cl_mem deslocamentos = null;
        cl_mem tamanhos = null;
        cl_mem alvo = null;
        cl_mem resultados = null;
        try {
            int[] erro = new int[1];
            palavras = bufferLeitura(dados.palavrasEmBytes().length, Pointer.to(dados.palavrasEmBytes()), erro);
            deslocamentos = bufferLeitura((long) dados.deslocamentos().length * Sizeof.cl_int, Pointer.to(dados.deslocamentos()), erro);
            tamanhos = bufferLeitura((long) dados.tamanhos().length * Sizeof.cl_int, Pointer.to(dados.tamanhos()), erro);
            alvo = bufferLeitura(dados.alvoEmBytes().length, Pointer.to(dados.alvoEmBytes()), erro);

            int[] porPalavra = new int[dados.quantidadePalavras()];
            resultados = clCreateBuffer(contexto, CL_MEM_WRITE_ONLY,
                (long) porPalavra.length * Sizeof.cl_int, null, erro);
            definirArgumentos(dados, palavras, deslocamentos, tamanhos, alvo, resultados);

            long global = arredondarParaCima(dados.quantidadePalavras(), tamanhoLocal);
            clEnqueueNDRangeKernel(fila, kernel, 1, null, new long[] {global}, new long[] {tamanhoLocal}, 0, null, null);
            clFinish(fila);
            clEnqueueReadBuffer(fila, resultados, CL_TRUE, 0,
                (long) porPalavra.length * Sizeof.cl_int, Pointer.to(porPalavra), 0, null, null);

            int ocorrencias = 0;
            for (int resultado : porPalavra) {
                ocorrencias += resultado;
            }
            return ocorrencias;
        } finally {
            liberar(palavras);
            liberar(deslocamentos);
            liberar(tamanhos);
            liberar(alvo);
            liberar(resultados);
        }
    }

    private cl_mem bufferLeitura(long bytes, Pointer ponteiro, int[] erro) {
        return clCreateBuffer(contexto, CL_MEM_READ_ONLY | CL_MEM_COPY_HOST_PTR, bytes, ponteiro, erro);
    }

    private void definirArgumentos(Main.DadosTexto dados, cl_mem palavras, cl_mem deslocamentos,
                                   cl_mem tamanhos, cl_mem alvo, cl_mem resultados) {
        clSetKernelArg(kernel, 0, Sizeof.cl_mem, Pointer.to(palavras));
        clSetKernelArg(kernel, 1, Sizeof.cl_mem, Pointer.to(deslocamentos));
        clSetKernelArg(kernel, 2, Sizeof.cl_mem, Pointer.to(tamanhos));
        clSetKernelArg(kernel, 3, Sizeof.cl_mem, Pointer.to(alvo));
        clSetKernelArg(kernel, 4, Sizeof.cl_int, Pointer.to(new int[] {dados.alvoEmBytes().length}));
        clSetKernelArg(kernel, 5, Sizeof.cl_int, Pointer.to(new int[] {dados.quantidadePalavras()}));
        clSetKernelArg(kernel, 6, Sizeof.cl_mem, Pointer.to(resultados));
    }

    private static cl_platform_id encontrarPlataformaComGpu() {
        int[] quantidade = new int[1];
        clGetPlatformIDs(0, null, quantidade);
        if (quantidade[0] == 0) {
            throw new RuntimeException("Nenhuma plataforma OpenCL foi encontrada.");
        }
        cl_platform_id[] plataformas = new cl_platform_id[quantidade[0]];
        clGetPlatformIDs(plataformas.length, plataformas, null);
        for (cl_platform_id plataforma : plataformas) {
            try {
                if (quantidadeGpus(plataforma) > 0) {
                    return plataforma;
                }
            } catch (CLException ignored) {
                // A plataforma não possui uma GPU OpenCL utilizável.
            }
        }
        throw new RuntimeException("Nenhuma GPU OpenCL foi encontrada.");
    }

    private static int quantidadeGpus(cl_platform_id plataforma) {
        int[] quantidade = new int[1];
        clGetDeviceIDs(plataforma, CL_DEVICE_TYPE_GPU, 0, null, quantidade);
        return quantidade[0];
    }

    private static cl_device_id encontrarGpu(cl_platform_id plataforma) {
        cl_device_id[] dispositivos = new cl_device_id[1];
        clGetDeviceIDs(plataforma, CL_DEVICE_TYPE_GPU, 1, dispositivos, null);
        return dispositivos[0];
    }

    private static long arredondarParaCima(int valor, int multiplo) {
        return ((long) valor + multiplo - 1) / multiplo * multiplo;
    }

    private static long informacaoLong(cl_device_id dispositivo, int parametro) {
        long[] valor = new long[1];
        clGetDeviceInfo(dispositivo, parametro, Sizeof.cl_long, Pointer.to(valor), null);
        return valor[0];
    }

    private static String informacaoTexto(cl_device_id dispositivo, int parametro) {
        long[] tamanho = new long[1];
        clGetDeviceInfo(dispositivo, parametro, 0, null, tamanho);
        byte[] valor = new byte[(int) tamanho[0]];
        clGetDeviceInfo(dispositivo, parametro, valor.length, Pointer.to(valor), null);
        return new String(valor, StandardCharsets.UTF_8).trim();
    }

    private String logCompilacao() {
        long[] tamanho = new long[1];
        clGetProgramBuildInfo(programa, dispositivo, CL_PROGRAM_BUILD_LOG, 0, null, tamanho);
        byte[] log = new byte[(int) tamanho[0]];
        clGetProgramBuildInfo(programa, dispositivo, CL_PROGRAM_BUILD_LOG, log.length, Pointer.to(log), null);
        return new String(log, StandardCharsets.UTF_8);
    }

    private static void liberar(cl_mem memoria) {
        if (memoria != null) {
            clReleaseMemObject(memoria);
        }
    }

    public String nomeDispositivo() {
        return nomeDispositivo;
    }

    public int tamanhoLocal() {
        return tamanhoLocal;
    }

    @Override
    public void close() {
        clReleaseKernel(kernel);
        clReleaseProgram(programa);
        clReleaseCommandQueue(fila);
        clReleaseContext(contexto);
    }
}
