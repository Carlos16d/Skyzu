# Integração Nativa Android v2 — Skyzu (`Carlos16d/Skyzu`)

Este pacote contém a interface nativa completa **Kotlin + XML** inspirada no **Nintendo Switch 2**, adaptada 1:1 para o pacote real **`org.stratoemu.strato`** de `https://github.com/Carlos16d/Skyzu`, **preservando todas as assinaturas originais e sem quebrar o núcleo C++ do emulador**.

> **Nota honesta:** Este ambiente não possui Android SDK / NDK / Gradle instalados (nem permissão para fazer push no seu GitHub), então os arquivos foram validados estruturalmente (XML bem formado + balanceamento de chaves/parênteses e conferência das assinaturas reais de `MainActivity.kt`, `AppItem.kt`, `AppSettings.kt`, `EmulationSettings.kt` e `EmulationActivity.kt`), prontos para compilar diretamente no **Android Studio**.

## Arquivos incluídos (v2 — Completo)

### Kotlin (`app/src/main/java/org/stratoemu/strato/...`)
1. `ui/Switch2FocusRingView.kt` — Anel luminoso animado Switch 2 (`#45E4FF → #0099FF → #006BFF → #2CD9FF → #B4F5FF`, `SweepGradient` rotativo, borda branca interna e aura pulsante para cards, linhas e círculos).
2. `ui/Switch2StatusIcons.kt` — `BatteryPillView` estilo iOS (porcentagem dentro da cápsula + verde carregando) e `WifiBarsView` espesso arredondado.
3. `ui/Switch2WallpaperView.kt` — Papel de parede nativo com presets (`none`/`waves`/`aurora`/`neon`/`grid`), imagem da galeria e modo **Fundo Dinâmico** animado.
4. `ui/ConsoleKeyboardDialog.kt` — Teclado translúcido estilo Switch 2 com Caps Lock persistente, cursor movível (`◀`/`▶`, `L`/`R`), `X` apaga, `Y` espaço, `Start` confirma, `B` cancela.
5. `ui/Switch2GameBananaOverlay.kt` — Navegador GameBanana completo com thumbnails reais, filtros por jogo (`L`/`R`), busca pelo teclado Switch 2 (`Y`), galeria de fotos (`◀`/`▶`) e **download direto no console** (`_aFiles` via `/apiv11/Mod/{id}/ProfilePage`).
6. `ui/Switch2GroupsOverlay.kt` — **Todos os Softwares & Grupos** com tela dividida **Selecionar Softwares para Adicionar** (cabeçalho fixo, grade 5 colunas com checkmarks, sidebar direita com `Buscar (Y)`, `Selecionados X / 200`, `+ Avançar`).
7. `ui/ConsoleMenuOverlay.kt` — Overlays fullscreen com navegação 100% por controle:
   - `showProfileScreen`: **Multi-conta** (criar/trocar/excluir), **171 avatares** reais de `assets/avatars/`, **12 cores** Switch 2, renomear no teclado Switch 2 e foto da galeria.
   - `showConsoleSettingsScreen`: **2 níveis Sidebar ↔ Conteúdo** (`Temas`: BRANCO=`0`, CINZA=`1`, PRETO=`2`, presets de papel de parede, Fundo Dinâmico, imagem da galeria; `Tela e Gráficos` `◀/▶`; `Áudio` com slider de volume + toggle; `Console`).
   - `showControllersScreen`: toggles + perfis separados (**Pro Controle**, **Joy-Con (E)**, **Joy-Con (D)**) + atalhos para `ControllerActivity` e `OnScreenEditActivity`.
   - `showDisplayGraphicsScreen`: ajuste bidirecional `◀/▶` de todas as opções de `EmulationSettings.global`.
   - `showDriversScreen`: Turnip, Purple Turnip, Adreno 8xx e PanVK direto do GitHub.
   - `showModsCheatsScreen`: abre `Switch2GameBananaOverlay` + **Traduções PT-BR (CNX)** com download direto no console.
   - `showAllSoftwareScreen`: abre `Switch2GroupsOverlay`.
   - `showAlbumScreen`: grade + **visualizador fullscreen** (`◀/▶`, `Y` compartilhar via `FileProvider` com fallback seguro, `X` excluir, `B` voltar).
8. `utils/ProfileManager.kt` — Persistência multi-conta, 12 cores, 171 avatares, foto da galeria e papel de parede (preservando 100% das chamadas originais).
9. `utils/GroupManager.kt` — Persistência JSON local dos Grupos de Jogos.
10. `utils/ConsoleSoundManager.kt` — SFX estéreo harmônico Switch 2 com volume ajustável (`0..100%`), `playMove`, `playDockTick`, `playSelect`, `playBack`, `playLaunch`, `playToggle`, `playControllerConnect`, `playControllerDisconnect`, `playShutter`, `playError`.
11. `utils/Switch2CaptureHelper.kt` — Captura nativa via `PixelCopy` para HOME e `EmulationActivity` (`SurfaceView` Vulkan), salvando PNG em `skyzu_album/`.
12. `adapter/AppViewItem.kt` — Aciona `Switch2FocusRingView` animado e escala suave nas capas.

### Recursos XML (`app/src/main/res/...`)
13. `layout/main_activity.xml` — Mantém 100% dos IDs de `MainActivityBinding`, com `console_wallpaper_view`, `console_battery_pill`, `console_wifi_icon`, `console_profile_ring`, dock sem sombra e **sem botão virtual Captura**.
14. `layout/app_item_switch_dock.xml` — IDs exatos de `AppItemSwitchDockBinding` + `Switch2FocusRingView`.
15. `drawable/bg_switch2_dock_pill.xml` — Pílula limpa sem sombra pesada.
16. `values/colors.xml` — Paletas dos temas **BRANCO**, **CINZA** e **PRETO**.
17. `xml/skyzu_file_paths.xml` — Caminhos seguros do `FileProvider` para compartilhar capturas do Álbum.

---

## Passos para aplicar no `Carlos16d/Skyzu`

### 1. Extrair o ZIP
Extraia o conteúdo de `skyzu-android-native.zip` diretamente na raiz do repositório `Carlos16d/Skyzu` (substituindo apenas os arquivos de interface listados acima).

### 2. Adicionar o `FileProvider` no `app/src/main/AndroidManifest.xml`
Logo abaixo do `<provider android:name=".provider.DocumentsProvider" ... />` existente:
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
*(Mesmo que esqueça este passo, `ConsoleMenuOverlay.showAlbumScreen` tem fallback `try/catch` e não fecha o app.)*

### 3. Ajustes no `MainActivity.kt`

Adicionar o launcher para escolher papel de parede da galeria (perto do `profileImagePicker`):
```kotlin
private val wallpaperImagePicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
    if (uri != null && ProfileManager.saveCustomWallpaper(this, uri)) {
        binding.consoleWallpaperView.refreshFromPrefs()
        ConsoleSoundManager.playSelect()
    }
}
```

No `onCreate`:
```kotlin
ConsoleSoundManager.init(this)
binding.consoleWallpaperView.refreshFromPrefs()
binding.consoleProfileRing.isCircle = true
binding.consoleProfileRing.showWhiteInnerRim = false
dockRings.forEach { ring ->
    if (ring is Switch2FocusRingView) {
        ring.isCircle = true
        ring.strokeWidthDp = 2.6f
        ring.showWhiteInnerRim = false
    }
}
```

No `batteryReceiver.onReceive`:
```kotlin
val pct = (level * 100) / scale
val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
binding.consoleBatteryPill.levelPercent = pct
binding.consoleBatteryPill.isCharging = charging
binding.consoleBatteryText.text = "$pct%"
```

Para abrir **Configurações 2 níveis**, **Álbum** e **Grupos** na dock (substituindo as ações desejadas):
```kotlin
// No botão de Configurações (dockBtnSettings):
ConsoleMenuOverlay.showConsoleSettingsScreen(
    context = this,
    onThemeChanged = { recreate() },
    onWallpaperChanged = { binding.consoleWallpaperView.refreshFromPrefs() },
    onPickWallpaper = { wallpaperImagePicker.launch("image/*") },
    onOrientationChanged = { applyOrientationPreference() }
)

// No botão Álbum (dockBtnRefresh):
ConsoleMenuOverlay.showAlbumScreen(this)

// Para abrir Todos os Softwares & Grupos (ex.: em hintOptions ou atalho):
ConsoleMenuOverlay.showAllSoftwareScreen(this, allLoadedGames) { game -> launchApp(game) }
```

No `onInputDeviceAdded` / `onInputDeviceRemoved`:
```kotlin
override fun onInputDeviceAdded(deviceId: Int) {
    updateControllerIndicator()
    ConsoleSoundManager.playControllerConnect()
}
override fun onInputDeviceRemoved(deviceId: Int) {
    updateControllerIndicator()
    ConsoleSoundManager.playControllerDisconnect()
}
```

No `onKeyDown` (botão físico **Captura / Share** do controle ou `F12`, **sem** botão virtual fixo):
```kotlin
KeyEvent.KEYCODE_F12,
KeyEvent.KEYCODE_SYSRQ,
KeyEvent.KEYCODE_BUTTON_MODE -> {
    Switch2CaptureHelper.captureActivity(this, "Skyzu_Home")
    return true
}
```

### 4. Captura dentro do jogo no `EmulationActivity.kt`
Adicione no `onKeyDown` (usando o `binding.gameView` real do `emu_activity.xml`):
```kotlin
KeyEvent.KEYCODE_F12,
KeyEvent.KEYCODE_SYSRQ,
KeyEvent.KEYCODE_BUTTON_MODE -> {
    org.stratoemu.strato.utils.Switch2CaptureHelper.captureActivity(
        activity = this,
        label = item?.title ?: "Skyzu",
        gameSurfaceView = binding.gameView
    )
    return true
}
```

### 5. Compilar no Android Studio
Abra o projeto no Android Studio e execute **Build > Make Project** ou:
```bash
./gradlew assembleDevDebug
```
