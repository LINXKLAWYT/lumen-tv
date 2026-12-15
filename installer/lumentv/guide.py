"""Texts shown in the installer. The full guide is also docs/GUIA.md in the repository."""

CONNECT_SHORT = (
    "En la TV: Ajustes > Preferencias del dispositivo > Información > pulsa 7 veces 'Compilación' para activar las "
    "Opciones de desarrollador. Entra en ellas y activa 'Depuración USB' (y 'Depuración de red' o 'ADB por red' si "
    "existe). En Google TV / Android 11+ puede que solo haya 'Depuración inalámbrica': mira la pestaña Guía. "
    "Después pulsa Buscar en mi red o escribe la IP de la TV (Ajustes > Red > Estado de la red).")

BACKUP_SHORT = (
    "Guarda en tu ordenador la lista de paquetes, los desactivados, getprop y todos los ajustes antes de cambiar nada. "
    "Se guarda en la carpeta LumenTV de tu usuario. Es obligatoria antes de la limpieza.")

CLEAN_SHORT = (
    "Propuesta según las listas probadas en TV reales. Nada se desinstala: se desactiva y se puede deshacer. Nunca se "
    "tocan el núcleo de Android, Play Store/Services, el teclado, el mando, el Bluetooth, las entradas HDMI ni los menús "
    "de fábrica. Las apps y funciones que usa la familia (streaming, asistente, Chromecast, duplicar pantalla, "
    "actualizaciones) vienen SIN marcar: márcalas solo si no las usáis. Se aplica en lotes pequeños, comprobando la TV "
    "tras cada uno.")

LAUNCHER_SHORT = (
    "Lumen TV es una pantalla de Inicio estilo Apple TV con tres estilos (Cristal, Neón y Cine). Se descarga de la última "
    "versión publicada en GitHub y se actualiza sola: una vez al día comprueba si hay versión nueva y te pide confirmar "
    "con el mando. Necesita Android 8.0 o superior. El launcher de serie solo se desactiva cuando Lumen ya es Inicio, y "
    "si Inicio no vuelve a Lumen se reactiva automáticamente.")

EXTRAS_SHORT = (
    "DNS privado con bloqueo de anuncios (AdGuard, Android 9+): bloquea anuncios y rastreadores en muchas apps, pero NO "
    "los de YouTube. Si tu router ya filtra por DNS (Pi-hole, AdGuard Home, VPN), no lo actives: el DNS privado se salta "
    "esas reglas. Se deshace con 'Quitar DNS'.")

RESTORE_SHORT = (
    "Reactiva todo lo que Lumen desactivó, devuelve la pantalla de Inicio de antes y los ajustes cambiados (DNS, "
    "salvapantallas). Lo que ya estaba desactivado de fábrica sigue igual. Para quitar Lumen TV del todo: tras restaurar, "
    "Ajustes > Apps > Lumen TV > Desinstalar.")

CLOSE_SHORT = (
    "Al terminar, cierra la puerta que abrimos: en Opciones de desarrollador pulsa 'Revocar autorizaciones de depuración "
    "USB' y desactiva 'Depuración USB', 'Depuración de red' y 'Depuración inalámbrica'. Reinicia la TV y pulsa Comprobar: "
    "solo 'CERRADO' (conexión rechazada) demuestra que el puerto está cerrado. El puerto 5555 no va cifrado: abierto, "
    "cualquiera en tu red podría controlar la TV. Lumen TV se sigue actualizando solo sin ADB.")

TEXT = """LUMEN TV — GUÍA RÁPIDA

Qué hace
  1. Se conecta a tu Android TV / Google TV por la red (ADB), sin cables y sin programas extra.
  2. Guarda una copia de seguridad completa en tu ordenador.
  3. Desactiva (no desinstala) rastreo, publicidad, promociones y apps preinstaladas que no usas, con una
     propuesta basada en 549 televisores probados y con protecciones que impiden romper la TV.
  4. Instala Lumen TV, una pantalla de Inicio limpia estilo Apple TV, con tres estilos y actualizaciones automáticas.
  5. Opcional: DNS con bloqueo de anuncios y salvapantallas de reloj.
  6. Todo se puede deshacer en la pestaña Restaurar.

Antes de empezar
  • La TV y el ordenador deben estar en la misma red.
  • Activa las Opciones de desarrollador: Ajustes > Preferencias del dispositivo > Información > pulsa 7 veces
    'Compilación' (en algunas marcas: Ajustes > Sistema > Acerca de).
  • En Opciones de desarrollador activa 'Depuración USB'. Si hay 'Depuración de red' / 'ADB por red', actívala también.
  • Si tienes algo conectado a los USB de la TV, ten en cuenta que algunas TV cortan su alimentación mientras la
    depuración está activa. Vuelve al desactivarla.

Google TV / Android 11 o más nuevo con solo 'Depuración inalámbrica'
  El instalador usa el puerto 5555. Si tu TV solo ofrece Depuración inalámbrica, ábrelo una vez con las
  platform-tools de Google (https://developer.android.com/tools/releases/platform-tools):
     adb pair IP:PUERTO_DE_EMPAREJAMIENTO      (código de 'Vincular con código')
     adb connect IP:PUERTO
     adb tcpip 5555
  Luego conecta aquí a IP:5555. Android apaga la depuración inalámbrica si se cae el Wi-Fi.
  Algún firmware usa otro puerto fijo (un proyector usaba 5877): prueba ese número en 'Puerto'.

Paso a paso
  1 Conectar: busca la TV o escribe su IP. Acepta en la TV el aviso '¿Permitir depuración USB?'.
  2 Copia de seguridad: pulsa el botón. Obligatorio.
  3 Limpieza: revisa la lista. Doble clic marca o desmarca. Lo que la familia usa viene sin marcar.
    Pulsa 'Desactivar los marcados'. Prueba Inicio, Entradas y Ajustes con el mando.
    Pulsa 'Reiniciar y comprobar': algunas TV reactivan paquetes al arrancar; se indica y se deja así.
  4 Launcher: 'Instalar desde GitHub' y luego 'Hacer Lumen TV la pantalla de Inicio'. Acepta desactivar el
    launcher de serie. Elige las apps del dock y pulsa 'Enviar dock'. Prueba los botones del mando.
  5 Extras: DNS con bloqueo de anuncios (si tu router no filtra ya) y salvapantallas.
  7 Cerrar ADB: desactiva la depuración en la TV, reinicia y comprueba que el puerto sale CERRADO.

En la TV
  • Ajustes de Lumen TV: mantén pulsado OK sobre el botón Ajustes de Inicio > Ajustes del launcher.
    Allí: Estilo (Cristal / Neón / Cine), columnas, filas, transparencia del dock, fondo, reloj y
    'Buscar actualizaciones'.
  • Mantén OK sobre una app para moverla, añadirla al dock o quitarla.
  • Actualizaciones: una vez al día Lumen TV mira GitHub. Si hay versión nueva verás 'Lumen TV x.y ya está
    disponible': pulsa Actualizar y confirma la instalación de Android con el mando. La primera vez Android puede
    pedir permitir que Lumen TV instale apps.

Si algo va mal
  • Una app que necesitas ya no aparece: pestaña Restaurar > Reactivar un paquete, o en la TV
    Ajustes > Apps > Ver todas > Apps del sistema > la app > Activar.
  • Inicio en negro: pulsa Restaurar todo. Si no hay conexión, Ajustes > Apps > el launcher de serie > Activar.
  • El instalador dice que la TV rechaza desactivar paquetes: ese firmware no lo permite (p. ej. Fire OS 5);
    usa el DNS con bloqueo de anuncios.
  • INSTALL_FAILED_VERIFICATION_FAILURE: esa TV no acepta APKs instalados por ADB; solo es posible la limpieza.
  • La TV no es Android (Tizen, webOS, Roku, VIDAA, SmartCast): Lumen no aplica. Visita
    https://cleanyour.tv/not-android para quitar el rastreo con el mando.

Créditos
  Lumen TV se basa en cleanyourtv (https://github.com/Gathin23/cleanyourtv), licencia MIT, (c) 2026 Gathin.
"""
