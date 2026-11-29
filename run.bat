@echo off
setlocal

if not exist bin mkdir bin
if not exist resultados mkdir resultados

echo [1/2] Compilando...
javac -encoding UTF-8 -cp "lib\jocl-2.0.4.jar" -d bin ^
src\Main.java ^
src\SerialCPU.java ^
src\ParallelCPU.java ^
src\ParallelGPU.java ^
src\Resultados.java

if errorlevel 1 (
    echo.
    echo Erro na compilacao.
    exit /b 1
)

echo.
echo [2/2] Executando benchmark...
java -cp "bin;lib\jocl-2.0.4.jar" Main %*

echo.
echo Concluido. Veja a pasta de saida escolhida (padrao: resultados).
endlocal
