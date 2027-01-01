package com.asistvoz.app.data

/** Acciones que puede ejecutar un comando de voz. */
enum class ActionType(val title: String, val description: String) {
    // Llamadas y WhatsApp
    LLAMAR_CONTACTO("Llamar a un contacto", "Marca un número de teléfono guardado"),
    ABRIR_CHAT_WHATSAPP("Abrir contacto (WhatsApp)", "Abre el chat de WhatsApp con el número guardado"),
    MENSAJE_WHATSAPP("Mensaje rápido (WhatsApp)", "Abre WhatsApp con un mensaje preescrito"),
    BUSCAR_GRUPO_WHATSAPP("Buscar grupo (WhatsApp)", "Abre WhatsApp, busca un grupo por su nombre exacto y toca el primer resultado (requiere accesibilidad)"),

    // Linterna
    LINTERNA_ON("Encender linterna", "Enciende el flash de la cámara"),
    LINTERNA_OFF("Apagar linterna", "Apaga el flash de la cámara"),

    // Apps y multimedia
    ABRIR_APP("Abrir una aplicación", "Abre una app instalada por su nombre de paquete"),
    ABRIR_URL("Abrir página web / enlace", "Abre una URL o enlace (páginas web, YouTube Music, etc.)"),
    REPRODUCIR_AUDIO("Reproducir audio", "Reproduce un archivo de audio local (MP3, WAV…)"),
    BUSCAR_MUSICA("Buscar música", "Busca y reproduce una canción o playlist por voz"),

    // Sonido y música
    MODO_SILENCIO("Modo silencio", "Silencia el teléfono (requiere acceso a No molestar)"),
    MODO_VIBRAR("Modo vibración", "Pone el teléfono en modo vibración"),
    MODO_NORMAL("Modo normal", "Restaura el timbre normal"),
    SUBIR_VOLUMEN("Subir volumen", "Sube el volumen de música o multimedia"),
    BAJAR_VOLUMEN("Bajar volumen", "Baja el volumen de música o multimedia"),
    MUSICA_ANTERIOR("Canción anterior", "Salta a la canción anterior"),
    MUSICA_PLAY_PAUSA("Reproducir / pausar música", "Alterna entre reproducir y pausar"),
    MUSICA_SIGUIENTE("Siguiente canción", "Salta a la siguiente canción"),

    // Temporizador y alarma
    TEMPORIZADOR("Temporizador", "Inicia un temporizador (minutos directos o con unidad: 5, 5m, 30s)"),
    ALARMA("Alarma", "Programa una alarma a la hora indicada"),

    // Sistema y pantalla
    ENCENDER_PANTALLA("Encender pantalla", "Despierta la pantalla con un wake lock temporal de 3 s"),
    WAKE_AND_OPEN_LOCKSCREEN(
        "Encender y mostrar desbloqueo",
        "Enciende la pantalla y desliza hacia arriba el bloqueo para mostrar PIN/patrón/huella " +
            "(no introduce contraseñas; requiere accesibilidad)"
    ),
    KEEP_SCREEN_ON(
        "Mantener pantalla encendida",
        "Mantiene la pantalla encendida con un WakeLock dedicado (máx. 30 min; se libera al detener la escucha)"
    ),
    ALLOW_SCREEN_OFF(
        "Permitir apagar pantalla",
        "Libera el bloqueo de pantalla encendida y devuelve el tiempo normal de suspensión"
    ),
    BLOQUEAR_PANTALLA("Bloquear pantalla", "Bloquea la pantalla (requiere accesibilidad)"),
    MENU_APAGADO("Menú de apagado", "Abre el menú de energía para apagar o reiniciar"),
    CAPTURA_PANTALLA("Captura de pantalla", "Toma una captura de pantalla (requiere accesibilidad)"),
    DESLIZAR_ABAJO("Deslizar pantalla abajo", "Desliza hacia abajo para bajar o pasar al siguiente video (requiere accesibilidad)"),
    DESLIZAR_ARRIBA("Deslizar pantalla arriba", "Desliza hacia arriba para avanzar al siguiente video o contenido (requiere accesibilidad)"),
    CLICK_PANTALLA("Click en pantalla", "Toca un punto exacto de la pantalla por coordenadas relativas x%,y% (requiere accesibilidad)"),
    DOBLE_CLICK_PANTALLA("Doble click en pantalla", "Toca dos veces un punto exacto de la pantalla por coordenadas relativas x%,y% (requiere accesibilidad)"),
    CLICK_MANTENIDO("Click mantenido en pantalla", "Mantiene pulsado un punto exacto de la pantalla por coordenadas relativas x%,y% (requiere accesibilidad)"),

    // Macros / secuencias
    MACRO("Macro / Secuencia", "Ejecuta varios pasos en orden con pausas configurables")
}
