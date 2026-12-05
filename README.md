# Apps de Edu

App para Android que muestra todas las apps de esta cuenta de GitHub que tienen un APK publicado, con dos botones por app:

- **Enviar**: baja la última versión y abre WhatsApp con el APK listo para mandar.
- **Instalar / Actualizar**: la instala o actualiza en este celular (o muestra **Al día**).

Las apps nuevas aparecen solas: alcanza con que el proyecto publique un `.apk` en *Releases*.

**Descargar el APK:** https://github.com/edufdc39-ship-it/apps-de-edu/releases/latest/download/AppsDeEdu.apk

## Cómo se compila

Cada cambio que se sube a `main` compila el APK automáticamente (GitHub Actions) y lo publica en *Releases*.
- `www/index.html`: la pantalla.
- `android/app/src/main/java/com/appsdeedu/app/EduPlugin.java`: bajar, enviar e instalar.
