package com.asistvoz.app.data

/** Acciones que puede ejecutar un comando de voz. */
enum class ActionType(val title: String, val description: String) {
    LINTERNA_ON("Encender linterna", "Enciende el flash de la cámara"),
    LINTERNA_OFF("Apagar linterna", "Apaga el flash de la cámara"),
    LLAMAR_CONTACTO("Llamar a un contacto", "Marca un número de teléfono guardado"),
    ABRIR_CHAT_WHATSAPP("Abrir contacto (WhatsApp)", "Abre el chat de WhatsApp con el número guardado"),
    ABRIR_APP("Abrir una aplicación", "Abre una app instalada por su nombre de paquete"),
    REPRODUCIR_AUDIO("Reproducir audio", "Reproduce un archivo de audio local (MP3, WAV…)")
}
