import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.IntSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Ponto de entrada: configura o experimento, prepara os textos e executa as medições. */
public class Main {
    private static final Pattern PALAVRA = Pattern.compile("[\\p{L}\\p{N}]+(?:['’][\\p{L}\\p{N}]+)*");
    private static final List<CasoTeste> CASOS_PADRAO = List.of(
        new CasoTeste(Path.of("dados", "DonQuixote-388208.txt"), "que"),
        new CasoTeste(Path.of("dados", "Dracula-165307.txt"), "the"),
        new CasoTeste(Path.of("dados", "MobyDick-217452.txt"), "the")
    );

    public static void main(String[] args) throws Exception {
        Opcoes opcoes = lerOpcoes(args);
        Files.createDirectories(opcoes.saida());

        List<DadosTexto> textos = new ArrayList<>();
        for (CasoTeste casoTeste : opcoes.casos()) {
            if (!Files.isRegularFile(casoTeste.arquivo())) {
                throw new IllegalArgumentException("Arquivo não encontrado: " + casoTeste.arquivo().toAbsolutePath());
            }
            DadosTexto dados = prepararTexto(casoTeste.arquivo(), casoTeste.palavra());
            textos.add(dados);
            System.out.printf("%s | alvo='%s' | %d palavras%n", dados.nomeArquivo(), dados.alvo(), dados.quantidadePalavras());
        }

        System.out.printf("%nExecuções por configuração: %d | Threads: %s%n%n",
            opcoes.execucoes(), Arrays.toString(opcoes.threads()));
        List<Resultados.Medicao> medicoes = executarCpu(textos, opcoes);

        if (!opcoes.somenteCpu()) {
            executarGpu(textos, opcoes, medicoes);
        }

        Resultados.gerar(opcoes.saida(), medicoes);
        System.out.println("\nArquivos atualizados em: " + opcoes.saida().toAbsolutePath());
        System.out.println("- resultados.csv\n- resumo.csv\n- grafico_tempo_medio.svg\n- grafico_speedup.svg");
    }

    private static List<Resultados.Medicao> executarCpu(List<DadosTexto> textos, Opcoes opcoes) {
        System.out.println("--- CPU ---");
        List<Resultados.Medicao> medicoes = new ArrayList<>();
        for (DadosTexto dados : textos) {
            int esperado = SerialCPU.contar(dados.palavras(), dados.alvo()); // aquecimento e referência de correção
            for (int execucao = 1; execucao <= opcoes.execucoes(); execucao++) {
                Resultados.Medicao medicao = medir(dados, "SerialCPU", 1, execucao,
                    () -> SerialCPU.contar(dados.palavras(), dados.alvo()));
                conferirContagem(medicao, esperado);
                medicoes.add(medicao);
                imprimir(medicao, opcoes.execucoes());
            }

            for (int threads : opcoes.threads()) {
                try (ParallelCPU contador = new ParallelCPU(threads)) {
                    contador.contar(dados.palavras(), dados.alvo()); // aquecimento do pool
                    for (int execucao = 1; execucao <= opcoes.execucoes(); execucao++) {
                        Resultados.Medicao medicao = medir(dados, "ParallelCPU", threads, execucao,
                            () -> contador.contar(dados.palavras(), dados.alvo()));
                        conferirContagem(medicao, esperado);
                        medicoes.add(medicao);
                        imprimir(medicao, opcoes.execucoes());
                    }
                }
            }
        }
        return medicoes;
    }

    private static void executarGpu(List<DadosTexto> textos, Opcoes opcoes, List<Resultados.Medicao> medicoes) {
        System.out.println();
        System.out.println("--- GPU OpenCL ---");
        try (ParallelGPU contador = new ParallelGPU(opcoes.tamanhoLocalGpu())) {
            System.out.println("Dispositivo: " + contador.nomeDispositivo());
            for (DadosTexto dados : textos) {
                int esperado = SerialCPU.contar(dados.palavras(), dados.alvo());
                contador.contar(dados); // aquecimento e envio inicial
                for (int execucao = 1; execucao <= opcoes.execucoes(); execucao++) {
                    Resultados.Medicao medicao = medir(dados, "ParallelGPU", contador.tamanhoLocal(), execucao,
                        () -> contador.contar(dados));
                    conferirContagem(medicao, esperado);
                    medicoes.add(medicao);
                    imprimir(medicao, opcoes.execucoes());
                }
            }
        } catch (Throwable e) {
            System.err.println("GPU/OpenCL indisponível: " + mensagemRaiz(e));
            System.err.println("As medições de CPU foram preservadas; instale/ative um driver OpenCL e execute novamente para incluir a GPU.");
        }
    }

    private static Resultados.Medicao medir(DadosTexto dados, String algoritmo, int configuracao,
                                             int execucao, IntSupplier operacao) {
        long inicio = System.nanoTime();
        int ocorrencias = operacao.getAsInt();
        double tempoMs = (System.nanoTime() - inicio) / 1_000_000.0;
        return new Resultados.Medicao(dados.nomeArquivo(), algoritmo, configuracao, execucao,
            dados.quantidadePalavras(), dados.bytesArquivo(), dados.alvo(), ocorrencias, tempoMs);
    }

    private static void conferirContagem(Resultados.Medicao medicao, int esperado) {
        if (medicao.ocorrencias() != esperado) {
            throw new IllegalStateException("Contagem incorreta em " + medicao.algoritmo() + ": "
                + medicao.ocorrencias() + " (esperado: " + esperado + ")");
        }
    }

    private static void imprimir(Resultados.Medicao medicao, int totalExecucoes) {
        String configuracao = medicao.algoritmo().equals("ParallelCPU") ? "(" + medicao.configuracao() + ")" : "";
        System.out.printf("%-15s %-3s | %-25s | %d/%d | %d ocorrências | %.3f ms%n",
            medicao.algoritmo(), configuracao, medicao.arquivo(), medicao.execucao(), totalExecucoes,
            medicao.ocorrencias(), medicao.tempoMs());
    }

    /** Mantém um único critério para CPU e GPU: palavras Unicode, números e apóstrofos internos. */
    private static DadosTexto prepararTexto(Path arquivo, String alvoOriginal) throws IOException {
        byte[] conteudo = Files.readAllBytes(arquivo);
        List<String> palavras = new ArrayList<>();
        List<Integer> deslocamentos = new ArrayList<>();
        List<Integer> tamanhos = new ArrayList<>();
        ByteArrayOutputStream palavrasEmBytes = new ByteArrayOutputStream();

        Matcher matcher = PALAVRA.matcher(new String(conteudo, StandardCharsets.UTF_8));
        while (matcher.find()) {
            String palavra = matcher.group().toLowerCase(Locale.ROOT);
            byte[] bytes = palavra.getBytes(StandardCharsets.UTF_8);
            palavras.add(palavra);
            deslocamentos.add(palavrasEmBytes.size());
            tamanhos.add(bytes.length);
            palavrasEmBytes.write(bytes);
        }
        String alvo = alvoOriginal.toLowerCase(Locale.ROOT);
        return new DadosTexto(arquivo.getFileName().toString(), alvo, palavras.toArray(String[]::new),
            palavrasEmBytes.toByteArray(), deslocamentos.stream().mapToInt(Integer::intValue).toArray(),
            tamanhos.stream().mapToInt(Integer::intValue).toArray(), alvo.getBytes(StandardCharsets.UTF_8), conteudo.length);
    }

    private static Opcoes lerOpcoes(String[] args) {
        Path pastaDados = Path.of("dados");
        Path saida = Path.of("resultados");
        Path arquivo = null;
        String palavra = null;
        int execucoes = 3;
        int[] threads = {2, 4, 8};
        int tamanhoLocalGpu = 64;
        boolean somenteCpu = false;

        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--data" -> pastaDados = Path.of(valor(args, ++i, "--data"));
                case "--out" -> saida = Path.of(valor(args, ++i, "--out"));
                case "--file" -> arquivo = Path.of(valor(args, ++i, "--file"));
                case "--word" -> palavra = valor(args, ++i, "--word");
                case "--runs" -> execucoes = Integer.parseInt(valor(args, ++i, "--runs"));
                case "--threads" -> threads = Arrays.stream(valor(args, ++i, "--threads").split(","))
                    .map(String::trim).mapToInt(Integer::parseInt).filter(n -> n > 0).distinct().toArray();
                case "--gpu-local" -> tamanhoLocalGpu = Integer.parseInt(valor(args, ++i, "--gpu-local"));
                case "--cpu-only" -> somenteCpu = true;
                case "--help", "-h" -> {
                    ajuda();
                    System.exit(0);
                }
                default -> throw new IllegalArgumentException("Opção desconhecida: " + args[i]);
            }
        }
        if (execucoes < 3 || threads.length == 0 || tamanhoLocalGpu <= 0) {
            throw new IllegalArgumentException("Use ao menos 3 execuções, uma ou mais threads positivas e GPU local positiva.");
        }
        if ((arquivo == null) != (palavra == null)) {
            throw new IllegalArgumentException("Use --file e --word juntos.");
        }
        if (palavra != null && palavra.isBlank()) {
            throw new IllegalArgumentException("A palavra pesquisada não pode ser vazia.");
        }
        List<CasoTeste> casos;
        if (arquivo == null) {
            casos = new ArrayList<>();
            for (CasoTeste caso : CASOS_PADRAO) {
                casos.add(new CasoTeste(pastaDados.resolve(caso.arquivo().getFileName()), caso.palavra()));
            }
        } else {
            casos = List.of(new CasoTeste(arquivo, palavra));
        }
        return new Opcoes(casos, saida, execucoes, threads, tamanhoLocalGpu, somenteCpu);
    }

    private static String valor(String[] args, int indice, String opcao) {
        if (indice >= args.length) {
            throw new IllegalArgumentException("Faltou o valor de " + opcao);
        }
        return args[indice];
    }

    private static void ajuda() {
        System.out.println("""
            Uso: ./run.sh [opções]  ou  run.bat [opções]
              --file caminho.txt --word palavra  Executa um TXT específico
              --data dados                       Pasta dos três TXT padrão
              --out resultados                   Pasta de saída
              --runs 3                           Execuções por configuração (mínimo 3)
              --threads 2,4,8                    Threads do ParallelCPU
              --gpu-local 64                     Tamanho local OpenCL
              --cpu-only                         Não tenta executar OpenCL
            """);
    }

    private static String mensagemRaiz(Throwable erro) {
        Throwable atual = erro;
        while (atual.getCause() != null) {
            atual = atual.getCause();
        }
        return atual.getMessage() == null ? atual.getClass().getSimpleName() : atual.getMessage();
    }

    private record CasoTeste(Path arquivo, String palavra) {
    }

    private record Opcoes(List<CasoTeste> casos, Path saida, int execucoes, int[] threads,
                          int tamanhoLocalGpu, boolean somenteCpu) {
    }

    /** Dados pré-processados uma vez, compartilhados por todos os algoritmos. */
    static record DadosTexto(String nomeArquivo, String alvo, String[] palavras, byte[] palavrasEmBytes,
                             int[] deslocamentos, int[] tamanhos, byte[] alvoEmBytes, long bytesArquivo) {
        int quantidadePalavras() {
            return palavras.length;
        }
    }
}
