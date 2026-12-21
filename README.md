<div align="center">

<img src="docs/img/back-hero.gif" width="320" alt="Traseira do POCO X8 Pro com os anéis de LED executando efeitos do Glint" />

# Glint

**Controle total do anel de LED RGB traseiro do POCO X8 Pro.**<br/>
Sem root. Sem PC. Sem Shizuku. Só instalar e usar.

[![Release](https://img.shields.io/github/v/release/crispinzz/Glint?style=flat-square&color=39e1ff)](https://github.com/crispinzz/Glint/releases/latest)
![Android](https://img.shields.io/badge/Android-11%2B-3ddc84?style=flat-square&logo=android&logoColor=white)
![HyperOS](https://img.shields.io/badge/HyperOS-4-ff6900?style=flat-square)
![Kotlin](https://img.shields.io/badge/Kotlin-100%25-7f52ff?style=flat-square&logo=kotlin&logoColor=white)
![License](https://img.shields.io/badge/licen%C3%A7a-MIT-white?style=flat-square)

[**⬇ Baixar APK**](https://github.com/crispinzz/Glint/releases/latest) · [Recursos](#recursos) · [Efeitos](#efeitos) · [Como funciona](#como-funciona)

</div>

---

## Telas

<div align="center">
<img src="docs/img/on.png" width="200" alt="Anel ligado" />
<img src="docs/img/effects.png" width="200" alt="Efeitos" />
<img src="docs/img/sequences.png" width="200" alt="Sequências" />
<img src="docs/img/apps.png" width="200" alt="Perfis por app" />
</div>

## Recursos

- 🎨 **Arco de cores** – arraste a bolinha e o anel acompanha em tempo real
- 🔆 **Brilho por gesto** – deslize para cima/baixo no centro, com vibração a cada passo
- ✨ **10 efeitos** com prévia animada idêntica ao que o LED faz
- 🎛️ **Velocidade ajustável** para todos os efeitos
- 💾 **Paleta** – salve suas cores favoritas (segure para apagar)
- 🔁 **Sequências** – monte uma fila de cores/efeitos que tocam um após o outro, em loop
- 📱 **Perfis por app** – cada app aberto pode ter sua cor, efeito ou sequência
- 🎵 **Ritmo inteligente** – em apps de música o anel pulsa com a batida (detecção de graves em tempo real)
- 🔄 **Volta sozinho** após reiniciar o celular
- ⚡ **Leve** – app nativo em Kotlin, sem bibliotecas, APK < 3 MB

## Efeitos

| | | | | |
|:-:|:-:|:-:|:-:|:-:|
| <img src="docs/img/fx-fixo.gif" width="140"/> | <img src="docs/img/fx-respirar.gif" width="140"/> | <img src="docs/img/fx-batimento.gif" width="140"/> | <img src="docs/img/fx-vela.gif" width="140"/> | <img src="docs/img/fx-mare.gif" width="140"/> |
| **Fixo** | **Respirar** | **Batimento** | **Vela** | **Maré** |
| <img src="docs/img/fx-aurora.gif" width="140"/> | <img src="docs/img/fx-brasa.gif" width="140"/> | <img src="docs/img/fx-arcoiris.gif" width="140"/> | <img src="docs/img/fx-piscar.gif" width="140"/> | <img src="docs/img/fx-sirene.gif" width="140"/> |
| **Aurora** | **Brasa** | **Arco-íris** | **Piscar** | **Sirene** |

> As animações acima são renderizadas a partir das mesmas fórmulas que o app usa no LED ([`Effects.kt`](app/src/main/java/dev/glint/Effects.kt) → [`docs/render_back.py`](docs/render_back.py)).

## Requisitos

| | |
|---|---|
| **Aparelho** | POCO X8 Pro (testado em HyperOS `OS4.0.3.0.XPJMIXM`, Android 17 / SDK 37) |
| **Root** | ❌ não precisa |
| **Modo desenvolvedor / Depuração USB** | ❌ não precisa |
| **PC / Shizuku** | ❌ não precisa |
| **Acesso de uso** | só para *Perfis por app* (o Android pede na primeira vez) |
| **Microfone/áudio** | só para o *Ritmo de música* — o app analisa o som que o celular toca, nada é gravado ou enviado |

Outros Xiaomi/POCO/Redmi com anel de LED e HyperOS 4 provavelmente funcionam — abra uma *issue* contando o resultado.

## Instalação

1. Baixe o `Glint-vX.Y.Z.apk` em [**Releases**](https://github.com/crispinzz/Glint/releases/latest).
2. Abra o arquivo e permita "instalar apps desconhecidos" quando o Android pedir.
3. Abra o Glint, toque no botão ⏻ e escolha uma cor.

O selo no topo mostra **Conectado** quando o anel foi encontrado (pode levar alguns segundos na primeira abertura).

## Como funciona

O HyperOS expõe o serviço de sistema `miui.lights.ILightsManager`. O Glint conversa com ele diretamente via Binder:

| Código | Método | Parcel |
|:-:|---|---|
| `2` | `setColorCommon` | `int color, String pkg, int styleType, int userId` |
| `4` | `setCustomLight` | `int color, int flashMode, int onMs, int offMs, int brightnessMode, String pkg, int styleType, int userId` |

O que descobrimos testando no aparelho:

- Uma chamada com o **mesmo `styleType`** da luz ativa é ignorada → cada quadro usa um `styleType` novo.
- "Apagar" com `onMs = 0` é ignorado → envie cor `0` com uma duração real.
- **Respirar** roda no próprio chip do LED: `flashMode = 0`, `onMs = subida<<16 | pausa`, `offMs = descida<<16 | pausa`.
- Os demais efeitos são quadros enviados a cada 100 ms.

Teste rápido pelo ADB (vermelho por 5 s):

```bash
adb shell service call miui.lights.ILightsManager 4 i32 -65536 i32 0 i32 5000 i32 0 i32 0 s16 com.android.camera i32 101 i32 0
```

<details>
<summary><b>Plano B: serviço auxiliar via ADB</b></summary>

Se uma atualização futura do HyperOS bloquear o acesso direto, o app já traz um auxiliar ([`Server.kt`](app/src/main/java/dev/glint/Server.kt)) que roda com o usuário `shell` — o mesmo truque do Shizuku, embutido. Com o celular no PC e a depuração USB ativa:

```bash
./start.sh      # Linux/macOS
start.bat       # Windows
```

O app detecta e usa o auxiliar automaticamente. Ele escuta apenas em `127.0.0.1` e exige um token. Precisa ser reiniciado a cada boot.
</details>

## Compilar

```bash
git clone https://github.com/crispinzz/Glint.git
cd Glint
./gradlew assembleDebug
```

Requer JDK 17+ e Android SDK 35.

## Créditos

Engenharia reversa inicial baseada em [Aura](https://github.com/tgvdufuture/Aura) e [HaloLight](https://github.com/fan-world-me/HaloLight). Obrigado!

Projeto independente, sem vínculo com Xiaomi ou POCO. Use por sua conta e risco.

## Licença

[MIT](LICENSE)
