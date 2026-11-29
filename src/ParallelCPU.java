import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Contagem com um pool fixo de threads. */
public final class ParallelCPU implements AutoCloseable {
    private final ExecutorService pool;
    private final int threads;

    public ParallelCPU(int threads) {
        if (threads <= 0) {
            throw new IllegalArgumentException("A quantidade de threads deve ser positiva.");
        }
        this.threads = threads;
        this.pool = Executors.newFixedThreadPool(threads);
    }

    public int contar(String[] palavras, String palavraProcurada) {
        int tamanhoBloco = (palavras.length + threads - 1) / threads;
        @SuppressWarnings({"unchecked", "rawtypes"})
        Future<Integer>[] tarefas = new Future[threads];

        for (int indice = 0; indice < threads; indice++) {
            int inicio = indice * tamanhoBloco;
            int fim = Math.min(palavras.length, inicio + tamanhoBloco);
            tarefas[indice] = pool.submit(() -> contarBloco(palavras, palavraProcurada, inicio, fim));
        }

        int ocorrencias = 0;
        try {
            for (Future<Integer> tarefa : tarefas) {
                ocorrencias += tarefa.get();
            }
            return ocorrencias;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("Execução paralela interrompida.", e);
        } catch (ExecutionException e) {
            throw new RuntimeException("Falha na execução paralela.", e.getCause());
        }
    }

    private static int contarBloco(String[] palavras, String alvo, int inicio, int fim) {
        int ocorrencias = 0;
        for (int i = inicio; i < fim; i++) {
            if (palavras[i].equals(alvo)) {
                ocorrencias++;
            }
        }
        return ocorrencias;
    }

    @Override
    public void close() {
        pool.shutdown();
    }
}
