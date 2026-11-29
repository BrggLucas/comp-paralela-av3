import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Grava as medições, calcula as estatísticas e gera os dois gráficos SVG. */
public final class Resultados {
    private Resultados() {
    }

    public static void gerar(Path pasta, List<Medicao> medicoes) throws IOException {
        List<Resumo> resumos = calcularResumos(medicoes);
        Files.writeString(pasta.resolve("resultados.csv"), csvMedicoes(medicoes), StandardCharsets.UTF_8);
        Files.writeString(pasta.resolve("resumo.csv"), csvResumos(resumos), StandardCharsets.UTF_8);
        gerarGraficoTempo(pasta.resolve("grafico_tempo_medio.svg"), resumos);
        gerarGraficoSpeedup(pasta.resolve("grafico_speedup.svg"), resumos);
    }

    private static List<Resumo> calcularResumos(List<Medicao> medicoes) {
        Map<Chave, List<Medicao>> grupos = new LinkedHashMap<>();
        for (Medicao medicao : medicoes) {
            grupos.computeIfAbsent(new Chave(medicao.arquivo(), medicao.algoritmo(), medicao.configuracao()), chave -> new ArrayList<>())
                .add(medicao);
        }
        Map<String, Double> serialPorArquivo = new LinkedHashMap<>();
        for (Map.Entry<Chave, List<Medicao>> grupo : grupos.entrySet()) {
            if (grupo.getKey().algoritmo().equals("SerialCPU")) {
                serialPorArquivo.put(grupo.getKey().arquivo(), media(grupo.getValue()));
            }
        }
        List<Resumo> resumos = new ArrayList<>();
        for (Map.Entry<Chave, List<Medicao>> grupo : grupos.entrySet()) {
            List<Medicao> itens = grupo.getValue();
            double media = media(itens);
            double minimo = itens.stream().mapToDouble(Medicao::tempoMs).min().orElse(0);
            double maximo = itens.stream().mapToDouble(Medicao::tempoMs).max().orElse(0);
            double somaQuadrados = 0;
            for (Medicao item : itens) {
                somaQuadrados += Math.pow(item.tempoMs() - media, 2);
            }
            double desvio = Math.sqrt(somaQuadrados / Math.max(1, itens.size() - 1));
            double serial = serialPorArquivo.getOrDefault(grupo.getKey().arquivo(), 0.0);
            double speedup = media > 0 && serial > 0 ? serial / media : 0;
            Medicao primeiro = itens.get(0);
            resumos.add(new Resumo(grupo.getKey(), itens.size(), media, desvio, minimo, maximo, speedup, primeiro.ocorrencias()));
        }
        return resumos;
    }

    private static double media(List<Medicao> medicoes) {
        return medicoes.stream().mapToDouble(Medicao::tempoMs).average().orElse(0);
    }

    private static String csvMedicoes(List<Medicao> medicoes) {
        StringBuilder csv = new StringBuilder("arquivo,algoritmo,configuracao,execucao,palavras,bytes,palavra_alvo,ocorrencias,tempo_ms\n");
        for (Medicao medicao : medicoes) {
            csv.append(valor(medicao.arquivo())).append(',').append(medicao.algoritmo()).append(',')
                .append(medicao.configuracao()).append(',').append(medicao.execucao()).append(',')
                .append(medicao.palavras()).append(',').append(medicao.bytes()).append(',')
                .append(valor(medicao.palavraAlvo())).append(',').append(medicao.ocorrencias()).append(',')
                .append(numero(medicao.tempoMs())).append('\n');
        }
        return csv.toString();
    }

    private static String csvResumos(List<Resumo> resumos) {
        StringBuilder csv = new StringBuilder("arquivo,algoritmo,configuracao,execucoes,media_ms,desvio_padrao_ms,min_ms,max_ms,speedup,ocorrencias\n");
        for (Resumo resumo : resumos) {
            csv.append(valor(resumo.chave().arquivo())).append(',').append(resumo.chave().algoritmo()).append(',')
                .append(resumo.chave().configuracao()).append(',').append(resumo.execucoes()).append(',')
                .append(numero(resumo.media())).append(',').append(numero(resumo.desvioPadrao())).append(',')
                .append(numero(resumo.minimo())).append(',').append(numero(resumo.maximo())).append(',')
                .append(numero(resumo.speedup())).append(',').append(resumo.ocorrencias()).append('\n');
        }
        return csv.toString();
    }

    private static void gerarGraficoTempo(Path arquivo, List<Resumo> resumos) throws IOException {
        gerarGrafico(arquivo, resumos, "Tempo médio por execução (ms)", false);
    }

    private static void gerarGraficoSpeedup(Path arquivo, List<Resumo> resumos) throws IOException {
        gerarGrafico(arquivo, resumos.stream().filter(r -> !r.chave().algoritmo().equals("SerialCPU")).toList(),
            "Speedup em relação ao SerialCPU", true);
    }

    private static void gerarGrafico(Path arquivo, List<Resumo> dados, String titulo, boolean usarSpeedup) throws IOException {
        int largura = 1400;
        int altura = 720;
        int esquerda = 90;
        int topo = 75;
        int base = 120;
        int larguraPlotagem = largura - esquerda - 35;
        int alturaPlotagem = altura - topo - base;
        double maximo = Math.max(1.0, dados.stream().mapToDouble(r -> usarSpeedup ? r.speedup() : r.media()).max().orElse(1));
        if (usarSpeedup) maximo = Math.max(2.0, maximo);

        List<String> arquivos = dados.stream().map(r -> r.chave().arquivo()).distinct().toList();
        List<Chave> configuracoes = dados.stream().map(Resumo::chave).map(c -> new Chave("", c.algoritmo(), c.configuracao()))
            .distinct().sorted(Comparator.comparingInt((Chave c) -> ordem(c.algoritmo())).thenComparingInt(Chave::configuracao)).toList();
        StringBuilder svg = cabecalhoSvg(largura, altura, titulo);
        grade(svg, esquerda, topo, larguraPlotagem, alturaPlotagem, maximo);
        int larguraGrupo = larguraPlotagem / Math.max(1, arquivos.size());
        int larguraBarra = Math.max(14, Math.min(45, larguraGrupo / Math.max(3, configuracoes.size() + 2)));

        for (int grupo = 0; grupo < arquivos.size(); grupo++) {
            String nomeArquivo = arquivos.get(grupo);
            int inicio = esquerda + grupo * larguraGrupo + (larguraGrupo - configuracoes.size() * larguraBarra) / 2;
            for (int indice = 0; indice < configuracoes.size(); indice++) {
                Chave configuracao = configuracoes.get(indice);
                Resumo resumo = buscar(dados, nomeArquivo, configuracao.algoritmo(), configuracao.configuracao());
                if (resumo == null) continue;
                double valor = usarSpeedup ? resumo.speedup() : resumo.media();
                int alturaBarra = (int) Math.round(valor / maximo * alturaPlotagem);
                int x = inicio + indice * larguraBarra;
                int y = topo + alturaPlotagem - alturaBarra;
                svg.append("<rect x=\"").append(x).append("\" y=\"").append(y).append("\" width=\"")
                    .append(larguraBarra - 3).append("\" height=\"").append(alturaBarra).append("\" fill=\"")
                    .append(cor(indice)).append("\"/>");
                svg.append("<text x=\"").append(x + larguraBarra / 2).append("\" y=\"").append(y - 5)
                    .append("\" text-anchor=\"middle\" font-size=\"10\">").append(numero(valor))
                    .append(usarSpeedup ? "x" : "").append("</text>");
            }
            svg.append("<text x=\"").append(esquerda + grupo * larguraGrupo + larguraGrupo / 2).append("\" y=\"")
                .append(altura - 76).append("\" text-anchor=\"middle\" font-size=\"13\">")
                .append(xml(nomeCurto(nomeArquivo))).append("</text>");
        }
        legenda(svg, configuracoes, esquerda, altura - 42);
        svg.append("</svg>");
        Files.writeString(arquivo, svg.toString(), StandardCharsets.UTF_8);
    }

    private static Resumo buscar(List<Resumo> resumos, String arquivo, String algoritmo, int configuracao) {
        for (Resumo resumo : resumos) {
            Chave chave = resumo.chave();
            if (chave.arquivo().equals(arquivo) && chave.algoritmo().equals(algoritmo) && chave.configuracao() == configuracao) return resumo;
        }
        return null;
    }

    private static StringBuilder cabecalhoSvg(int largura, int altura, String titulo) {
        StringBuilder svg = new StringBuilder("<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"").append(largura)
            .append("\" height=\"").append(altura).append("\" viewBox=\"0 0 ").append(largura).append(' ').append(altura)
            .append("\"><rect width=\"100%\" height=\"100%\" fill=\"white\"/><style>text{font-family:Arial,sans-serif;fill:#222}</style>");
        return svg.append("<text x=\"").append(largura / 2).append("\" y=\"38\" text-anchor=\"middle\" font-size=\"24\" font-weight=\"bold\">")
            .append(titulo).append("</text>");
    }

    private static void grade(StringBuilder svg, int esquerda, int topo, int largura, int altura, double maximo) {
        for (int i = 0; i <= 5; i++) {
            double y = topo + altura - i * altura / 5.0;
            svg.append("<line x1=\"").append(esquerda).append("\" y1=\"").append(y).append("\" x2=\"")
                .append(esquerda + largura).append("\" y2=\"").append(y).append("\" stroke=\"#dddddd\"/>");
            svg.append("<text x=\"").append(esquerda - 8).append("\" y=\"").append(y + 4).append("\" text-anchor=\"end\" font-size=\"12\">")
                .append(numero(maximo * i / 5)).append("</text>");
        }
    }

    private static void legenda(StringBuilder svg, List<Chave> configuracoes, int x, int y) {
        for (int i = 0; i < configuracoes.size(); i++) {
            Chave chave = configuracoes.get(i);
            int posicao = x + i * 145;
            svg.append("<rect x=\"").append(posicao).append("\" y=\"").append(y).append("\" width=\"14\" height=\"14\" fill=\"")
                .append(cor(i)).append("\"/><text x=\"").append(posicao + 19).append("\" y=\"").append(y + 12)
                .append("\" font-size=\"11\">").append(rotulo(chave)).append("</text>");
        }
    }

    private static int ordem(String algoritmo) {
        return switch (algoritmo) { case "SerialCPU" -> 0; case "ParallelCPU" -> 1; case "ParallelGPU" -> 2; default -> 9; };
    }

    private static String rotulo(Chave chave) {
        return chave.algoritmo().equals("SerialCPU") ? "Serial" : chave.algoritmo().replace("Parallel", "") + " " + chave.configuracao();
    }

    private static String cor(int indice) {
        String[] cores = {"#4C78A8", "#F58518", "#E45756", "#72B7B2", "#54A24B"};
        return cores[indice % cores.length];
    }

    private static String nomeCurto(String arquivo) {
        return arquivo.startsWith("DonQuixote") ? "Don Quixote" : arquivo.replace("-217452.txt", "").replace("-165307.txt", "");
    }

    private static String numero(double valor) {
        return String.format(Locale.US, "%.3f", valor);
    }

    private static String valor(String texto) {
        return texto.contains(",") || texto.contains("\"") ? "\"" + texto.replace("\"", "\"\"") + "\"" : texto;
    }

    private static String xml(String texto) {
        return texto.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    public record Medicao(String arquivo, String algoritmo, int configuracao, int execucao, int palavras,
                           long bytes, String palavraAlvo, int ocorrencias, double tempoMs) {
    }

    private record Chave(String arquivo, String algoritmo, int configuracao) {
    }

    private record Resumo(Chave chave, int execucoes, double media, double desvioPadrao,
                          double minimo, double maximo, double speedup, int ocorrencias) {
    }
}
