# Skyzu Switch 2 v3 — pacote corrigido

## O que foi corrigido

O build `Build Release APK #30`, no commit `11b16cd8403a4ac5d14d7012f8a26411ba154fa4`, parava em `:app:compileMainlineReleaseKotlin` por incompatibilidade de tipos genéricos entre os itens do carrossel e o `GenericAdapter` do projeto.

O adaptador trabalha com `GenericListItem<ViewBinding>`. Os três itens do carrossel agora usam esse mesmo tipo:

- `AppViewItem`
- `ImportSlotViewItem`
- `AllSoftwareCircleViewItem`

Os `ViewBinding` concretos são convertidos com casts seguros no `bind()`, de acordo com o binding que cada factory realmente cria. Isso também permite que `MainActivity` reconheça os três tipos nas seleções do carrossel.

## Como aplicar

1. Faça uma cópia da pasta do projeto ou confirme que seu backup Git está atualizado.
2. Extraia este ZIP na raiz do projeto `Skyzu/`, mantendo a estrutura `app/...` e permitindo mesclar/substituir os arquivos.
3. Compile com `./gradlew assembleMainlineRelease` (ou execute o workflow Release do GitHub Actions).

Este ZIP é um overlay de arquivos da interface, não um repositório Android completo. Ele não inclui Gradle Wrapper, bibliotecas C++, submódulos nem o restante do projeto.

## Escopo preservado

A correção não modifica C++, JNI, firmware/keys, `EmulationActivity` nem arquivos de mapeamento de controle físico/virtual. A única alteração feita sobre o ZIP recebido foi em `app/src/main/java/org/stratoemu/strato/adapter/AppViewItem.kt`, para corrigir os tipos genéricos que causaram a falha da CI.

## Validação feita aqui

- Os 17 arquivos XML contidos no overlay foram analisados e estão bem formados.
- Os IDs de `MainActivityBinding` usados em `MainActivity.kt` correspondem aos IDs do `main_activity.xml`.
- O teste isolado dos tipos genéricos usados pelo `GenericAdapter` compilou com `kotlinc`.
- A compilação completa Gradle/Android não foi executada neste ambiente, pois o ZIP é somente um overlay e não contém o projeto completo nem seus submódulos.
