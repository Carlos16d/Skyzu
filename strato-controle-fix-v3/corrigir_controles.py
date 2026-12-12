#!/usr/bin/env python3
"""Aplica a correção v3 de controles no Skyzu/Strato.

Base: commit 65315d5a9b9975acd76b296c921d4aa5b135b066.
Execute na raiz do repositório (a pasta que contém .git/ e app/):
    python corrigir_controles.py

Cria backups .bak e é idempotente. Não altera a parte de updates/DLCs.
"""
from pathlib import Path
import sys

ROOT = Path.cwd()


def patch_file(relative_path: str, replacements: list[tuple[str, str, str]]) -> None:
    path = ROOT / relative_path
    if not path.is_file():
        raise FileNotFoundError(f"Arquivo não encontrado: {relative_path}. Execute na raiz do Skyzu.")

    original_bytes = path.read_bytes()
    original = original_bytes.decode("utf-8")
    newline = "\r\n" if "\r\n" in original else "\n"
    text = original.replace("\r\n", "\n")
    changed = False

    for label, old, new in replacements:
        if new in text:
            print(f"[OK] Já aplicado: {relative_path} — {label}")
            continue
        count = text.count(old)
        if count != 1:
            raise RuntimeError(
                f"Não consegui aplicar '{label}' em {relative_path}: "
                f"esperava 1 ocorrência e encontrei {count}. Nenhum arquivo deste passo foi gravado."
            )
        text = text.replace(old, new, 1)
        changed = True
        print(f"[PATCH] {relative_path} — {label}")

    if changed:
        backup = path.with_name(path.name + ".bak")
        if not backup.exists():
            backup.write_bytes(original_bytes)
        path.write_bytes(text.replace("\n", newline).encode("utf-8"))


def patch_one_of(relative_path: str, label: str, variants: list[tuple[str, str]], final_text: str) -> None:
    """Replace exactly one supported old variant, or accept the final text."""
    path = ROOT / relative_path
    if not path.is_file():
        raise FileNotFoundError(f"Arquivo não encontrado: {relative_path}. Execute na raiz do Skyzu.")
    original_bytes = path.read_bytes()
    original = original_bytes.decode("utf-8")
    newline = "\r\n" if "\r\n" in original else "\n"
    text = original.replace("\r\n", "\n")
    if final_text in text:
        print(f"[OK] Já aplicado: {relative_path} — {label}")
        return
    matches = [(old, new) for old, new in variants if text.count(old) == 1]
    if len(matches) != 1:
        counts = [text.count(old) for old, _ in variants]
        raise RuntimeError(
            f"Não consegui aplicar '{label}' em {relative_path}: "
            f"variantes encontradas={counts}. Confira a versão dos arquivos."
        )
    old, new = matches[0]
    text = text.replace(old, new, 1)
    backup = path.with_name(path.name + ".bak")
    if not backup.exists():
        backup.write_bytes(original_bytes)
    path.write_bytes(text.replace("\n", newline).encode("utf-8"))
    print(f"[PATCH] {relative_path} — {label}")


def patch_npad_header() -> None:
    path = ROOT / "app/src/main/cpp/skyline/input/npad.h"
    if not path.is_file():
        raise FileNotFoundError("npad.h não encontrado. Execute na raiz do Skyzu.")
    original_bytes = path.read_bytes()
    original = original_bytes.decode("utf-8")
    newline = "\r\n" if "\r\n" in original else "\n"
    text = original.replace("\r\n", "\n")
    import re
    field = re.search(r"^\s*bool available\{(true|false)\};[^\n]*$", text, re.MULTILINE)
    if field:
        if field.group(1) == "false":
            print("[OK] Já aplicado: npad.h — disponibilidade default false")
            return
        replacement = re.sub(r"available\{true\}", "available{false}", field.group(0))
        text = text[:field.start()] + replacement + text[field.end():]
    else:
        marker = "        NpadDevice *device{nullptr}; //!< A pointer to the NpadDevice that all events from this are redirected to"
        if text.count(marker) != 1:
            raise RuntimeError("Não consegui localizar o campo device de GuestController em npad.h.")
        text = text.replace(marker, marker + "\n        bool available{false}; //!< Whether this slot has an active host input", 1)
    backup = path.with_name(path.name + ".bak")
    if not backup.exists():
        backup.write_bytes(original_bytes)
    path.write_bytes(text.replace("\n", newline).encode("utf-8"))
    print("[PATCH] npad.h — disponibilidade default false (compatível com código-base e v2)")


def main() -> int:
    if not (ROOT / ".git").exists() or not (ROOT / "app").is_dir():
        print("ERRO: execute este script na raiz do repositório Skyzu (onde ficam .git/ e app/).")
        return 2

    try:
        # Kotlin: aceita o código original ou a versão intermediária v2.
        final_input_handler = """val connectedDescriptors = InputDevice.getDeviceIds().asSequence().mapNotNull { deviceId ->
            InputDevice.getDevice(deviceId)?.takeUnless { it.isVirtual }?.descriptor
        }.toSet()

        // A entrada virtual ocupa o slot 0 somente quando não existe outro Player
        // associado a um dispositivo físico conectado. Se o controle físico foi
        // salvo no slot 1 ou superior, ele passa a ser o primeiro Npad ativo do jogo.
        val hasMappedInput = inputManager.eventMap.any { (host, guest) ->
            guest?.id == controller.id && host != null && connectedDescriptors.contains(host.descriptor)
        }
        val hasOtherMappedInput = controller.id == 0 && inputManager.eventMap.any { (host, guest) ->
            guest != null && guest.id != 0 && host != null && connectedDescriptors.contains(host.descriptor)
        }
        val hasConnectedInput = hasMappedInput || (controller.id == 0 && !hasOtherMappedInput)
"""
        old_input_v1 = """val connectedDescriptors = InputDevice.getDeviceIds().mapNotNull { deviceId ->
            InputDevice.getDevice(deviceId)?.takeUnless { it.isVirtual }?.descriptor
        }.toSet()
        val hasConnectedInput = controller.id == 0 || inputManager.eventMap.any { (host, guest) ->
            guest?.id == controller.id && host != null && connectedDescriptors.contains(host.descriptor)
        }
"""
        old_input_v2 = """val connectedDescriptors = InputDevice.getDeviceIds().asSequence().mapNotNull { deviceId ->
            InputDevice.getDevice(deviceId)?.takeUnless { it.isVirtual }?.descriptor
        }.toSet()
        val hasConnectedInput = controller.id == 0 || inputManager.eventMap.any { (host, guest) ->
            guest?.id == controller.id && host != null && connectedDescriptors.contains(host.descriptor)
        }
"""
        patch_one_of(
            "app/src/main/java/org/stratoemu/strato/input/InputHandler.kt",
            "corrigir Kotlin e não ativar o Player virtual junto de um físico em outro slot",
            [(old_input_v1, final_input_handler), (old_input_v2, final_input_handler)],
            final_input_handler,
        )

        # Repara mapeamento antigo/duplicado: um descriptor Android não pode
        # continuar enviando botões para vários Players após o plug-and-play.
        patch_file(
            "app/src/main/java/org/stratoemu/strato/input/ControllerAutoMapper.kt",
            [
                (
                    "persistir alterações mesmo quando o tamanho do mapa não muda",
                    """        for (device in connectedGamepads()) {
            val oldSize = inputManager.eventMap.size
            autoMap(inputManager, device, layout, preserveExisting = true)?.let {
                results.add(it)
                changed = changed || it.activated || inputManager.eventMap.size != oldSize
            }
        }
""",
                    """        for (device in connectedGamepads()) {
            val previousMap = inputManager.eventMap.toMap()
            autoMap(inputManager, device, layout, preserveExisting = true)?.let {
                results.add(it)
                changed = changed || it.activated || previousMap != inputManager.eventMap
            }
        }
""",
                ),
                (
                    "consolidar descriptor salvo em mais de um Player",
                    """        val descriptor = device.descriptor
        val existingIds = mappedControllerIds(inputManager, descriptor)
        if (preserveExisting && existingIds.size > 1)
            return null

        val id : Int
""",
                    """        val descriptor = device.descriptor
        val existingIds = mappedControllerIds(inputManager, descriptor)
        var preserveCurrentMapping = preserveExisting

        val id : Int
""",
                ),
                (
                    "reconstruir apenas o descriptor que estava duplicado",
                    """        } else if (preserveExisting && existingIds.size == 1) {
            // Complete a partial map in its existing player slot instead of silently skipping it
            // or moving the controller to another player.
            id = existingIds.single()
        } else {
""",
                    """        } else if (preserveExisting && existingIds.size == 1) {
            // Complete a partial map in its existing player slot instead of silently skipping it
            // or moving the controller to another player.
            id = existingIds.single()
        } else if (preserveExisting && existingIds.size > 1) {
            // A previous build may have left this same Android device mapped to multiple
            // Switch Players. Keep one slot (prefer Player 1), remove only this descriptor's
            // duplicate entries, and regenerate its standard mapping in that one slot.
            id = if (existingIds.contains(0)) 0 else existingIds.minOrNull()!!
            inputManager.eventMap.entries.removeAll { (host, _) -> host?.descriptor == descriptor }
            preserveCurrentMapping = false
        } else {
""",
                ),
                (
                    "usar a política de preservação corrigida ao escrever o mapa",
                    """        writeMapping(inputManager.eventMap, device.descriptor, device.vendorId, AxisInfo(device), id, inputManager.controllers[id]!!.type, layout, preserveExisting)
""",
                    """        writeMapping(inputManager.eventMap, device.descriptor, device.vendorId, AxisInfo(device), id, inputManager.controllers[id]!!.type, layout, preserveCurrentMapping)
""",
                ),
            ],
        )

        # C++: corrige também o caso em que o script v2 já adicionou available=true.
        patch_npad_header()

        # JNI: aceita o arquivo original ou a versão intermediária v2 sem log.
        final_jni = """extern \"C\" JNIEXPORT void JNICALL Java_org_stratoemu_strato_input_InputHandler_00024Companion_setController(JNIEnv *, jobject, jint index, jint type, jint partnerIndex, jboolean available) {
    auto input{InputWeak.lock()};
    if (!input)
        return;
    std::lock_guard guard(input->npad.mutex);
    input->npad.controllers[static_cast<size_t>(index)] = skyline::input::GuestController{
        static_cast<skyline::input::NpadControllerType>(type),
        static_cast<skyline::i8>(partnerIndex),
        nullptr,
        available == JNI_TRUE
    };
    LOGI(\"Host controller slot {}: type={}, available={}, partner={}\", index, type, available == JNI_TRUE, partnerIndex);
}
"""
        old_jni_v1 = """extern \"C\" JNIEXPORT void JNICALL Java_org_stratoemu_strato_input_InputHandler_00024Companion_setController(JNIEnv *, jobject, jint index, jint type, jint partnerIndex) {
    auto input{InputWeak.lock()};
    std::lock_guard guard(input->npad.mutex);
    input->npad.controllers[static_cast<size_t>(index)] = skyline::input::GuestController{static_cast<skyline::input::NpadControllerType>(type), static_cast<skyline::i8>(partnerIndex)};
}
"""
        old_jni_v2 = """extern \"C\" JNIEXPORT void JNICALL Java_org_stratoemu_strato_input_InputHandler_00024Companion_setController(JNIEnv *, jobject, jint index, jint type, jint partnerIndex, jboolean available) {
    auto input{InputWeak.lock()};
    if (!input)
        return;
    std::lock_guard guard(input->npad.mutex);
    input->npad.controllers[static_cast<size_t>(index)] = skyline::input::GuestController{
        static_cast<skyline::input::NpadControllerType>(type),
        static_cast<skyline::i8>(partnerIndex),
        nullptr,
        available == JNI_TRUE
    };
}
"""
        patch_one_of(
            "app/src/main/cpp/emu_jni.cpp",
            "receber available pelo JNI e registrar o estado do slot",
            [(old_jni_v1, final_jni), (old_jni_v2, final_jni)],
            final_jni,
        )

        # Npad: tanto a alocação normal quanto o fallback só aceitam slots ativos.
        patch_file(
            "app/src/main/cpp/skyline/input/npad.cpp",
            [
                (
                    "não alocar Player sem dispositivo disponível",
                    """                if (controller.device)
                    continue;
""",
                    """                if (controller.device || !controller.available)
                    continue;
""",
                ),
                (
                    "não criar fallback portátil/Joy-Con para slot inativo",
                    """            if (controller.device || controller.type != NpadControllerType::ProController)
                continue;
""",
                    """            if (controller.device || !controller.available || controller.type != NpadControllerType::ProController)
                continue;
""",
                ),
            ],
        )

    except Exception as exc:
        print(f"\nERRO: {exc}", file=sys.stderr)
        print("Se houve alteração parcial, restaure os arquivos .bak antes de repetir.", file=sys.stderr)
        return 1

    print("\nCorreção v3 aplicada.")
    print("Backups .bak foram criados para os arquivos modificados.")
    print("Compile o workflow Build APKs. O emulation.log agora registrará a disponibilidade dos slots.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
