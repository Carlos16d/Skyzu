# Strato / Skyzu — correção de controles v3

**Base esperada:** commit `65315d5a9b9975acd76b296c921d4aa5b135b066` (`Fix: Controle duplicado (arquivos do ChatGPT)`).

## O que esta versão corrige

1. Corrige o erro Kotlin `IntArray.mapNotNull` que impediu o GitHub Actions de compilar.
2. Faz o JNI receber e encaminhar o quarto argumento `available` que o Kotlin já envia. Antes, o C++ recebia apenas três argumentos e descartava esse estado.
3. O nativo só aloca ou converte para portátil/Joy-Con os slots que realmente estão disponíveis.
4. Se o mesmo descriptor Android estiver salvo em mais de um Player, consolida o mapeamento em um único slot e recria as entradas desse dispositivo, sem apagar mapas de outros controles.
5. O slot virtual/touch do Player 1 fica inativo enquanto o controle físico conectado estiver associado a outro slot. Assim, o controle físico passa a ocupar o primeiro Npad do jogo em vez de criar um segundo jogador junto do controle virtual.
6. Registra no `emulation.log` o tipo e a disponibilidade de cada slot enviado pelo Android.

## Aplicação

Extraia este ZIP e copie `corrigir_controles.py` para a raiz do repositório Skyzu, ao lado de `.git/` e da pasta `app/`. Execute:

```bash
python corrigir_controles.py
```

O script cria arquivos `.bak` antes de alterar cada arquivo e pode ser executado novamente sem duplicar as alterações.

Depois confira o resumo do script e execute o workflow **Build APKs**. O passo de upload só acontecerá se a compilação terminar sem erros.

## Testes depois de gerar o APK

- Com o GameSir X2s conectado antes de abrir o jogo, testar primeiro Mario 3D World.
- Abrir Pokémon Let's Go com o mesmo controle: deve haver apenas um slot físico elegível para fallback, preferindo portátil; não deve surgir Joy-Con de um segundo slot inativo.
- Desconectar o GameSir e confirmar que o controle virtual/touch volta a funcionar.
- Se ainda houver falha no Mario, enviar o novo `emulation.log`; a linha `Host controller slot ... available=...` ajudará a identificar qual Player recebeu o controle.

**Limitação:** este pacote é um patch de código-fonte. Não contém APK e ainda precisa passar pelo GitHub Actions e por teste físico com o GameSir X2s.
