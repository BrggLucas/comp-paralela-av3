/** Contagem sequencial: um único laço sobre as palavras já preparadas. */
public final class SerialCPU {
    private SerialCPU() {
    }

    public static int contar(String[] palavras, String palavraProcurada) {
        int ocorrencias = 0;
        for (String palavra : palavras) {
            if (palavra.equals(palavraProcurada)) {
                ocorrencias++;
            }
        }
        return ocorrencias;
    }
}
