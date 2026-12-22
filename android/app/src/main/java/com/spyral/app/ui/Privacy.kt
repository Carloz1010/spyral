package com.spyral.app.ui

/** What Spyral uses and what it never takes, shown in Configuración. Keep in step with src-tauri/terms.txt. */
object Privacy {
    val uses = listOf(
        "Tus ajustes, tu Client ID, tus estaciones y las canciones, duraciones y portadas de tus playlists, guardados solo en la carpeta privada de Spyral en este teléfono.",
        "De Spotify: qué suena, para mostrarlo con su portada; si cada canción está en tus Me gusta, y guardar la que suena cuando tocas el corazón.",
        "Un permiso de Spotify que dura una hora y solo vive en la memoria mientras Spyral está abierta.",
    )

    val never = listOf(
        "Tu contraseña ni tu correo: inicias sesión en la app de Spotify, no en Spyral.",
        "Lo que haces en otras apps: la barra solo reacciona a los toques sobre ella y su menú.",
        "Tus contactos, fotos, archivos ni ubicación.",
        "Nada sale hacia el autor ni hacia terceros: sin servidor, cuentas, estadísticas, publicidad ni copias de seguridad. Solo se habla con Spotify.",
    )
}
