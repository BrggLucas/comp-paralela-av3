# Análise comparativa de algoritmos com uso de paralelismo

**Universidade de Fortaleza — Computação Paralela e Concorrente**  
**Participantes:** Lucas Gabriel e Elísio Raulino

## Resumo

Este trabalho compara três métodos de contagem de palavras em arquivos TXT utilizando Java: execução serial na CPU, execução paralela na CPU e execução paralela na GPU com OpenCL. Foram realizadas 45 medições com três textos de tamanhos diferentes. Os resultados mostram que o paralelismo em CPU apresentou os menores tempos médios nos testes realizados.

## Introdução

O objetivo é analisar como o paralelismo afeta o desempenho de uma busca de palavras. Foram implementadas três versões:

- **SerialCPU:** percorre todas as palavras em um laço simples e conta as ocorrências.
- **ParallelCPU:** divide as palavras em blocos, utiliza um pool de threads e soma os resultados parciais.
- **ParallelGPU:** utiliza JOCL 2.0.4 e OpenCL para comparar as palavras em paralelo na GPU. A CPU soma os resultados devolvidos pelo kernel.

## Metodologia

O experimento foi realizado no Windows 11, com Java 17 (Temurin), processador AMD Ryzen 7 5700X (8 núcleos físicos) e GPU NVIDIA GeForce RTX 4060 Ti.

Foram utilizados os três arquivos disponibilizados pelo professor:

| Texto | Tamanho (bytes) | Palavras | Palavra pesquisada |
|---|---:|---:|---|
| Don Quixote | 2.225.840 | 386.780 | que |
| Dracula | 890.389 | 165.660 | the |
| Moby Dick | 1.276.285 | 220.126 | the |

Os arquivos são lidos e separados em palavras antes da medição, utilizando o mesmo critério para os três algoritmos. A comparação é feita sem distinção entre maiúsculas e minúsculas.

Cada configuração foi aquecida antes das três repetições: SerialCPU, ParallelCPU com 2, 4 e 8 threads e ParallelGPU com work-group local de 64 itens. A quantidade de threads controla o paralelismo da CPU, sem fixar a execução em núcleos físicos específicos.

O tempo foi medido com `System.nanoTime()`, convertido para milissegundos. A medição não inclui a leitura dos textos, a criação do pool nem a compilação do kernel; no caso da GPU, inclui o envio e a recuperação dos dados e sua soma final.

Foram registradas **45 medições** (3 textos × 5 configurações × 3 repetições) e calculados média, desvio-padrão, mínimo, máximo e speedup. Testes preliminares também foram realizados no WSL, mas o OpenCL não estava disponível nesse ambiente. Para a comparação completa, foram utilizados apenas os resultados do Windows.

## Resultados e discussão

Os três métodos retornaram as mesmas contagens:

| Texto | Ocorrências |
|---|---:|
| Don Quixote | 20.769 |
| Dracula | 8.104 |
| Moby Dick | 14.727 |

### Tempo médio de execução (ms)

| Texto | SerialCPU | CPU 2 threads | CPU 4 threads | CPU 8 threads | ParallelGPU |
|---|---:|---:|---:|---:|---:|
| Don Quixote | 2,557 | 3,233 | 0,863 | 1,010 | 7,067 |
| Dracula | 1,230 | 0,792 | 0,724 | 0,669 | 1,715 |
| Moby Dick | 1,473 | 1,032 | 0,927 | 0,850 | 2,209 |

![Tempo médio de execução](resultados/grafico_tempo_medio.svg)

A CPU com 4 threads obteve o melhor tempo em Don Quixote (0,863 ms). Para Dracula e Moby Dick, a configuração com 8 threads foi a mais rápida. A versão com 2 threads apresentou maior variação no texto Don Quixote (desvio-padrão de 3,308 ms), influenciada pela primeira execução de 7,052 ms.

### Speedup

O speedup é a razão entre o tempo médio serial e o tempo médio paralelo. Valores superiores a 1 indicam ganho de desempenho.

![Speedup das configurações paralelas](resultados/grafico_speedup.svg)

O maior ganho observado foi de 2,964× em Don Quixote com 4 threads. A GPU apresentou speedup inferior a 1 em todos os textos. Isso pode ser explicado pelo baixo custo da contagem e pelo tempo necessário para transferir os dados e recuperar os resultados da GPU.

O paralelismo não garante que o uso de mais threads ou de uma GPU seja sempre mais rápido. Os resultados representam o ambiente e os textos utilizados.

- [Medições individuais (CSV)](resultados/resultados.csv)
- [Estatísticas completas (CSV)](resultados/resumo.csv)

## Conclusão

Os três métodos realizaram corretamente a contagem. Nos testes realizados, a CPU paralela apresentou os melhores resultados, enquanto a GPU foi mais lenta do que a versão serial. O desempenho depende do tamanho dos dados, da quantidade de threads e do custo de comunicação com a GPU.

## Como executar no Windows

É necessário ter o JDK 17 ou superior instalado e um driver de vídeo com suporte ao OpenCL para a execução na GPU.

A biblioteca fornecida pelo professor já está em `lib/jocl-2.0.4.jar`. Não é necessário instalar outras dependências.

Abra o Prompt de Comando na pasta do projeto e execute:

```bat
run.bat --out resultados_teste
```

O programa compila o código, executa os testes e gera os CSVs e gráficos. A opção `--out` evita sobrescrever os resultados originais.

Para pesquisar uma palavra em um arquivo específico:

```bat
run.bat --file dados/Dracula-165307.txt --word the --out teste_dracula
```

Se o OpenCL não estiver disponível, o programa informa a limitação e salva os resultados da CPU.

## Referências

- ORACLE. Java SE 17 API — [ExecutorService](https://docs.oracle.com/en/java/javase/17/docs/api/java.base/java/util/concurrent/ExecutorService.html).
- ORACLE. Java SE 17 API — [System](https://docs.oracle.com/en/java/javase/17/docs/api/java.base/java/lang/System.html).
- KHRONOS GROUP. [OpenCL](https://www.khronos.org/opencl/).
- JOCL. [Java bindings for OpenCL](https://github.com/gpu/JOCL).
- Enunciado e arquivos TXT disponibilizados na atividade.

## Anexos — Códigos das implementações

O código-fonte completo está nas seguintes classes:

| Arquivo | Função |
|---|---|
| [Main.java](src/Main.java) | Preparação dos dados, configurações, medição e validação. |
| [SerialCPU.java](src/SerialCPU.java) | Contagem sequencial. |
| [ParallelCPU.java](src/ParallelCPU.java) | Contagem por pool de threads. |
| [ParallelGPU.java](src/ParallelGPU.java) | Gerenciamento do OpenCL, memória e execução da GPU. |
| [count_words.cl](src/count_words.cl) | Kernel OpenCL de comparação das palavras. |
| [Resultados.java](src/Resultados.java) | Estatísticas, CSVs e gráficos. |

### Trechos principais

**SerialCPU — contagem sequencial:**

```java
int ocorrencias = 0;
for (String palavra : palavras) {
    if (palavra.equals(palavraProcurada)) {
        ocorrencias++;
    }
}
return ocorrencias;
```

**ParallelCPU — divisão dos blocos e envio das tarefas:**

```java
int tamanhoBloco = (palavras.length + threads - 1) / threads;
for (int indice = 0; indice < threads; indice++) {
    int inicio = indice * tamanhoBloco;
    int fim = Math.min(palavras.length, inicio + tamanhoBloco);
    tarefas[indice] = pool.submit(
        () -> contarBloco(palavras, palavraProcurada, inicio, fim));
}
```

**ParallelGPU — kernel OpenCL:**

```c
int i = get_global_id(0);
if (i >= wordCount) return;

int match = (lengths[i] == targetLength);
int offset = offsets[i];
for (int j = 0; match && j < targetLength; j++) {
    if (wordData[offset + j] != target[j]) match = 0;
}
results[i] = match;
```

### Link do projeto no GitHub

https://github.com/BrggLucas/comp-paralela-av3

