# Guía de Lumen TV

```text
LUMEN TV — GUÍA RÁPIDA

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
```

Esta misma guía aparece en el instalador, en la pestaña *Guía*.
