# Lumen TV

**Limpia tu Android TV o Google TV y ponle una pantalla de Inicio propia, a tu gusto, que se actualiza sola.**

🌐 **Web: https://linxklawyt.github.io/lumen-tv/**

Lumen TV son tres piezas:

| | Qué es |
|---|---|
| **App Lumen TV** (ordenador) | Para Windows (con instalador) y Linux. Se conecta a la TV por la red y, paso a paso y sin saber nada técnico: hace una copia de seguridad, desactiva el rastreo, la publicidad y las apps preinstaladas que no usas, instala el launcher y lo deja como Inicio. Todo se puede deshacer, y la app se actualiza sola. |
| **Lumen TV (launcher)** | Cinco pantallas de Inicio (**Esfera**, **Carrusel**, **Raíl**, **Índice** y **Cortina**), tres estilos (**Cristal**, **Neón** y **Cine**), y tu propio fondo y salvapantallas, con fotos o GIF enviados desde el ordenador. Incluye sus propios **Ajustes** (sonido, imagen, red, bloqueo de anuncios, apps, salvapantallas y sistema), que abren los de la tele cuando hace falta. Una vez al día mira si hay versión nueva en GitHub y te ofrece instalarla con un clic del mando. |
| **Lumen Media** (reproductor) | Vídeos, fotos y música de un USB o de la propia tele: subtítulos (`.srt`, `.vtt`, `.ass` y los internos), varios audios, velocidad, «Seguir viendo» y presentación de fotos. App aparte y opcional; se instala desde la app del ordenador, en *Launcher*, y se actualiza sola. |

Funciona en Android TV y Google TV con Android 8.0 o superior (la limpieza también en versiones anteriores).
No funciona en TV que no son Android (Samsung Tizen, LG webOS, Roku, Hisense VIDAA, Vizio SmartCast).

## Descargar

Última versión: **[Releases](https://github.com/LINXKLAWYT/lumen-tv/releases/latest)**

- Windows 10/11: `LumenTV-Setup-Windows.exe` (instala la app en tu usuario, sin permisos de administrador)
- Linux: `LumenTV-Linux.tar.gz` (`tar xzf …` y `./LumenTV/LumenTV`; se abre en el navegador)
- macOS: más adelante.

La app descarga sola la última versión del launcher. No necesitas Python, Java ni nada más. Si Avast u otro antivirus
la bloquea al principio, mira [Preguntas](https://linxklawyt.github.io/lumen-tv/faq.html#antivirus).

## Cómo se usa (5 minutos)

1. **En la TV**, activa las Opciones de desarrollador: *Ajustes > Preferencias del dispositivo > Información*, pulsa
   7 veces *Compilación*. Dentro de *Opciones de desarrollador* activa **Depuración USB** (y *Depuración de red* si
   existe).
2. **Abre Lumen TV** y sigue los pasos:
   1. **Conectar**: *Buscar en mi red* y *Conectar*. Acepta en la TV *¿Permitir depuración USB?*.
   2. **Copia de seguridad**.
   3. **Limpieza**: revisa la propuesta y pulsa *Desactivar los marcados*. Las apps que usa la familia (Netflix,
      YouTube, el asistente, Chromecast…) vienen **sin marcar**.
   4. **Launcher**: *Instalar desde GitHub* y *Hacer Lumen TV la pantalla de Inicio*. Elige tus apps favoritas. En *Personalizar* cambias la pantalla de inicio, el fondo y el salvapantallas.
   5. **Extras**: DNS con bloqueo de anuncios (opcional).
   7. **Cerrar ADB**: desactiva la depuración en la TV, reiníciala y comprueba que el puerto sale **CERRADO**.

La guía completa, con Google TV, problemas y soluciones, está en **[docs/GUIA.md](docs/GUIA.md)** y dentro del
programa, en la pestaña *Guía*.

## Que lo haga una IA

¿Usas Claude Code, Codex, Gemini CLI, Cursor o algo parecido? Copia el prompt en
**[español](site/prompts/es.txt)** o **[English](site/prompts/en.txt)** (también en la
[web](https://linxklawyt.github.io/lumen-tv/ia.html)) y pégaselo. Usa la versión de terminal, que es el mismo motor de la
app con las mismas protecciones, y te pregunta antes de cada cambio:

```bash
cd installer && python -m lumentv --json --host 192.168.1.50 probe
```

Las reglas para agentes están en [AGENTS.md](AGENTS.md).

## Seguridad

- **Nunca se desinstala nada**: se desactiva, y la pestaña *Restaurar* lo devuelve todo como estaba.
- La app **se niega** a tocar el núcleo de Android, Play Store y Play Services, el teclado, el mando, el
  Bluetooth, las entradas HDMI y el sintonizador, y los menús de fábrica. Las reglas vienen de televisores reales que
  dejaron de arrancar o perdieron las entradas.
- El launcher de serie solo se desactiva cuando Lumen TV ya es Inicio. Si al pulsar Inicio no aparece Lumen, se
  reactiva solo.
- Las actualizaciones se descargan por HTTPS, se comprueba su SHA-256 y Android solo instala una versión firmada con
  la misma clave que la anterior.
- Al terminar, **cierra ADB**: el puerto 5555 no va cifrado.

## Actualizaciones

- **En la TV:** automático. Una vez al día Lumen TV lee el `update.json` de la última release. Si hay versión nueva,
  aparece *Lumen TV x.y.z ya está disponible*: *Actualizar* y confirmar. También desde *Ajustes del launcher >
  Buscar actualizaciones*.
- **Desde el PC:** paso *Launcher* > *Instalar desde GitHub* (necesita la depuración activada).
- **La app del ordenador:** al abrirse mira si hay versión nueva; en Windows se descarga, se verifica con
  `SHA256SUMS.txt`, se instala encima y se vuelve a abrir.

Ni Lumen TV ni ninguna app puede sustituir las actualizaciones de Android o del fabricante: eso requiere el firmware
firmado por la marca.

## Para desarrolladores

- `launcher/`: app Android (Java, minSdk 26). Pantallas de inicio en `HomeLayout.java` y `HomeStage.java`, salvapantallas en `SaverView.java`, estilos en `app/src/main/assets/styles/*.json`, actualizador en
  `Updater.java`.
- `launcher/media/`: Lumen Media (Java, Media3 ExoPlayer), su propio APK. `Scanner.java` busca los archivos y `PlayerActivity.java` los reproduce.
- `installer/`: la app. Python (`lumentv/core.py`, `safety.py`, `catalog.py`) con interfaz web (`lumentv/webui/`) en
  una ventana nativa (pywebview). `python -m lumentv` abre la ventana, `python -m lumentv --browser` la abre en el
  navegador y `python -m lumentv --host IP suggest` es la versión de terminal. Tests: `python -m unittest discover -s tests`.
  Instalador de Windows: `installer/windows/LumenTV.iss` (Inno Setup).
- `installer/lumentv/data/lists/`: 549 listas probadas en TV reales (de cleanyourtv).
- Publicar una versión: [docs/PUBLICAR.md](docs/PUBLICAR.md).

## Créditos y licencia

MIT. Lumen TV se basa en [cleanyourtv](https://github.com/Gathin23/cleanyourtv) (MIT, © 2026 Gathin): el launcher, las
listas probadas y las reglas de seguridad. Lumen Media usa [AndroidX Media3](https://github.com/androidx/media) (Apache 2.0). La tipografía Outfit es OFL 1.1 (`launcher/FONT-LICENSE-OFL.txt`).
