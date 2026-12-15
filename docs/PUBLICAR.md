# Publicar una versión de Lumen TV

Cada versión publicada llega sola a todas las TV con Lumen TV (aviso + un clic) y al instalador.

## Una sola vez: la clave de firma

Android solo instala una actualización si va firmada con **la misma clave** que la versión instalada. La clave está en
`C:\Users\Didac\LumenTV-claves\` (`lumentv.jks` y `clave.txt` con la contraseña).

- **Haz copia de esa carpeta** en un sitio seguro (un USB, un gestor de contraseñas). Si se pierde, las TV no podrán
  actualizarse nunca más: habría que desinstalar Lumen TV en cada una e instalarlo de nuevo.
- **No la subas nunca a GitHub.** El `.gitignore` ya excluye `*.jks`.
- En GitHub, *Settings > Secrets and variables > Actions*, deben existir:
  - `LUMEN_KEYSTORE_B64`: el archivo `lumentv.jks` en base64. En PowerShell:
    `[Convert]::ToBase64String([IO.File]::ReadAllBytes("$env:USERPROFILE\LumenTV-claves\lumentv.jks"))`
  - `LUMEN_KEYSTORE_PASSWORD`: la contraseña de `clave.txt`.

## Cada versión

1. Haz los cambios y súbelos a `main`. El flujo **ci** comprueba que todo compila y que pasan los tests.
2. Crea una etiqueta con número de versión (`vMAYOR.MENOR.PARCHE`, siempre mayor que la anterior) y un mensaje, que
   será la nota que verán en la TV:

   ```powershell
   git tag -a v1.1.0 -m "Nuevo estilo Neón más brillante y arreglos en el dock"
   git push origin v1.1.0
   ```

3. El flujo **release** (pestaña *Actions*) compila y firma el APK, crea `update.json` y empaqueta el instalador
   para Windows, macOS y Linux, y lo publica todo en *Releases*. Tarda unos 10 minutos.
4. En menos de un día cada TV muestra *Lumen TV 1.1.0 ya está disponible*. Para probarlo ya: en la TV, *Ajustes del
   launcher > Buscar actualizaciones*.

El número de versión interno sale de la etiqueta: `v1.2.3` → `10203`. No reutilices ni bajes números.

## Probar antes de publicar

Para compilar en tu PC una versión de prueba firmada con la clave oficial:

```powershell
$env:JAVA_HOME = (Get-ChildItem "$env:USERPROFILE\android-build\jdk-17*").FullName
$env:JAVA_TOOL_OPTIONS = "-Djavax.net.ssl.trustStoreType=Windows-ROOT"
$env:LUMEN_KEYSTORE = "$env:USERPROFILE\LumenTV-claves\lumentv.jks"
$env:LUMEN_KEYSTORE_PASSWORD = "<contraseña de clave.txt>"
cd launcher; .\gradlew.bat assembleRelease -PversionCode=10001 -PversionName=1.0.1-prueba
```

E instálala con el instalador: pestaña *Launcher* > *Instalar desde un archivo APK…*
(`launcher\app\build\outputs\apk\release\app-release.apk`).
