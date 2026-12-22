# Skyzu — Interface Nativa Nintendo Switch 2 (v4 — Capas/Keys Corrigidos + UI Polida)

Este pacote contém **apenas Kotlin + XML + VectorDrawable + Canvas nativos** (zero WebView, zero Compose) + **patches pontuais de carregamento de capas/chaves** (`nsp.cpp`, `xci.cpp`, `loader_jni.cpp`, `KeyReader.kt`, `RomFile.kt`, `MainViewModel.kt`, `KeyPickerPreference.kt`) feitos sob medida para o repositório **`Carlos16d/Skyzu` (`org.stratoemu.strato`)**, mantendo intacta a correção de `ViewBinding` / `GenericAdapter` do commit `0da9798`.

---

## O que foi corrigido nesta v4 (Bugs de capas / keys + UI)

1. **Causa raiz das capas sumindo (`nsp.cpp` / `xci.cpp`):** `GetIcon()` esquecia `language::ToString(...)` no fallback (e `BrazilianPortuguese` não é mapeado diretamente). Agora tenta o idioma solicitado → `language::ToString(GetFirstSupportedTitleLanguage())` (com guarda `supportedTitleLanguages != 0`) → `AmericanEnglish` → `Japanese` → qualquer `icon_*.dat` não vazio no `controlRomFs`.
2. **Corrupção do cache `roms.bin` (`RomFile.kt`):** `AppEntry.readObject()` chamava `BitmapFactory.decodeStream(input)` direto no `ObjectInputStream` compartilhado, o que podia consumir bytes do próximo jogo e gerar capas nulas. Agora grava/lê bytes com prefixo de tamanho (`writeInt` + `readFully`) e incrementa `serialVersionUID = 2L` para renovar o cache antigo automaticamente.
3. **Metadados e leitura de ROMs tolerantes (`RomFile.kt` & `loader_jni.cpp`):** preserva nome/versão/título/autor mesmo se um campo ou ícone vier vazio, usa `programId` como fallback quando `saveDataOwnerId` é zero, envolve `openFileDescriptor`/`populate` em `try/catch` (sem fechar `pfd` prematuramente no HyperOS 16) e faz parsing case-insensitive de `.tik`/`.nca`.
4. **Chaves `prod.keys` / `title.keys` case-insensitive e atualização imediata (`KeyReader.kt`, `MainViewModel.kt`, `MainActivity.kt`, `KeyPickerPreference.kt`):** normaliza nomes e chaves para minúsculo (o `key_store.cpp` compara em minúsculo), limpa comentários `#`/`;`, remove `roms.bin` e reescaneia assim que keys novas são importadas, salva o cache também no `checkRomHash()` e usa assinatura estável sem depender de `hashCode()` de `Bitmap`.
5. **Compatibilidade `0da9798` preservada (`AppViewItem.kt`):** mantém `GenericListItem<ViewBinding>` / `SwitchDockBinding` e corrige `areContentsTheSame` para refletir mudanças de capa e seleção.
6. **Polimento visual Switch 2 nativo:** `Switch2FocusRingView` mais nítido (sem borrão pesado), borda hairline na dock pill, abas **`L` — `Jogos (N)` | `Grupos (M)` — `R`** com collage `1+2` e botão `+ Criar Grupo` circular azul suave em `Switch2GroupsOverlay`, **3 cards visuais de tema (`BRANCO` / `CINZA` / `PRETO`)** + **5 chips de fundo (`Padrão`, `Ondas`, `Aurora`, `Neon`, `Grade`) + `Da Galeria`** + **`Testar Som`** + barra azul vertical na sidebar de `Configurações`, e estado vazio com ícone de câmera desenhado em Canvas no **`Álbum (0)`**.

## O que foi incluído / mantido da v3

1. **`MainActivity.kt` pronto (drop-in)** — substitui o antigo `MainActivity.kt` mantendo Hilt (`@AndroidEntryPoint`), `AppSettings`, `MainViewModel`, `BatteryReceiver`, `InputDeviceListener` e todos os launchers reais (`documentPicker`, `profileImagePicker`, `wallpaperImagePicker`, `prodKeysPicker`, `titleKeysPicker`, `updateNspPicker`, `modZipPicker`, `saveImportPicker`, `saveExportLauncher`).
2. **Ícones vetoriais Switch 2 (`res/drawable/ic_dock_*.xml`)** — substitui os ícones antigos (Joy-Con vermelho/azul, banana amarela, seta roxa) pelos 7 vetores limpos e fiéis:
   - `0` Controles (ciano monocromático)
   - `1` Tela e Gráficos (azul)
   - `2` Drivers GPU (verde)
   - `3` Traduções e Mods (âmbar)
   - `4` Álbum (azul)
   - `5` Importar (laranja)
   - `6` Configurações (ardósia)
3. **Carrossel Switch 2 completo** — capas quadradas 174dp sem sombra pesada, título flutuando limpo acima do card focado (sem sobrepor o avatar!), card cinza **`Importar`** e botão circular **`Todos os Softwares e Grupos`** (4 quadrados).
4. **Menu de Controles em Canvas (`Switch2ControllerArtView`)** — arte fiel do **Pro Controle 2**, **Joy-Con 2 (E)** e **Joy-Con 2 (D)**, com abas `L/R`, layout de botões, `Switch2ToggleView` e sliders de **Zona Morta (Analógico E/D e Gatilhos)**.
5. **Opções, Mods e Traduções (`Switch2GameOptionsOverlay`)** — substitui o antigo bottom sheet `AppDialog` com **Updates/DLCs (`ContentInstaller`)**, **Mods/Cheats (`ContentInstaller`)**, **Saves (`SaveManagementUtils`)**, **GameBanana**, **Traduções PT-BR (CNX)** e **Configurações deste Jogo**.
6. **Central `Importar, Exportar e Compartilhar` (`Switch2ImportHubOverlay`)** — abas `Jogos | Keys | Firmware | Saves` (`L/R`) com importação real de `prod.keys`/`title.keys` (`KeyReader`), ROMs, saves e acesso seguro ao instalador nativo JNI de Firmware.
7. **Perfil de `<NOME>` com sidebar** (`Perfil | Convites | Amigos | Editar Perfil`), 171 avatares, 12 cores, foto da galeria e troca/criação de contas.
8. **Tela e Gráficos (`< valor >`) + Configurações 2 níveis** (BRANCO / CINZA / PRETO, papel de parede dinâmico/galeria, áudio, idioma).
9. **Teclado virtual Switch 2 4x12** (`ConsoleKeyboardDialog`) com setas de cursor `◀ ▶`, Caps Lock fixo e badges circulares pretos.
10. **GameBanana e Grupos corrigidos** — cards com altura aumentada (`158dp`) para não cortar texto no anel ciano, rodapés com cápsulas circulares pretas `Ⓐ`/`Ⓑ`/`Ⓧ`/`Ⓨ`/`⊕`/`L/R` e abertura radial no Álbum.
11. **Transição ao iniciar jogo (`Switch2LaunchTransitionView`)** + animações únicas de foco/clique em cada ícone do dock (`Switch2DockAnimator`).
12. **Indicador 4 LEDs + mini controle no canto inferior esquerdo** e sons de conectar/desconectar controle.

---

## Como aplicar no seu repositório Skyzu

1. Extraia o conteúdo deste ZIP **direto na raiz do projeto `Skyzu/`** (mesclando a pasta `app/` e substituindo os arquivos correspondentes).
2. **(Opcional, para compartilhar capturas e `prod.keys` em outros apps)** — adicione dentro de `<application>` no `app/src/main/AndroidManifest.xml`:
```xml
<provider
    android:name="androidx.core.content.FileProvider"
    android:authorities="${applicationId}.fileprovider"
    android:exported="false"
    android:grantUriPermissions="true">
    <meta-data
        android:name="android.support.FILE_PROVIDER_PATHS"
        android:resource="@xml/skyzu_file_paths" />
</provider>
```
3. **(Opcional, para captura de tela dentro do jogo)** — no `onKeyDown` de `EmulationActivity.kt`:
```kotlin
if (keyCode == KeyEvent.KEYCODE_F12 || keyCode == KeyEvent.KEYCODE_SYSRQ || keyCode == KeyEvent.KEYCODE_BUTTON_MODE) {
    org.stratoemu.strato.utils.Switch2CaptureHelper.captureActivity(this, appItem?.title ?: "Skyzu", binding.gameView)
    return true
}
```
4. **Avatares**: mantenha seus PNGs em `app/src/main/assets/avatars/`.
5. **Compile no Android Studio** (Build › Rebuild Project ou `./gradlew assembleDebug`).
   - *Observação*: o `FirmwareImportPreference.kt` original **não foi alterado**, garantindo que os métodos JNI `fetchFirmwareVersion` / `extractFonts` continuem funcionando sem nenhum erro.
