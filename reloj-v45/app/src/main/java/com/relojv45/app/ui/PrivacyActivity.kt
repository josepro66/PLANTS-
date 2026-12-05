package com.relojv45.app.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Explicacion de privacidad que Health Connect muestra al pedir permisos. */
class PrivacyActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            RelojTheme {
                Surface(Modifier.fillMaxSize()) {
                    Column(
                        Modifier.systemBarsPadding().verticalScroll(rememberScrollState()).padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text("Privacidad", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        Text(
                            "Reloj V45 lee del reloj tus pasos, tu pulso y tu sueño y los guarda solo en este teléfono. " +
                                "Si activas Health Connect, la app escribe esos mismos datos en Health Connect para que " +
                                "otras apps que tú autorices (Google Fit, etc.) puedan verlos.",
                        )
                        Text("La app no tiene cuentas ni servidores: no envía tus datos de salud a ningún sitio. " +
                            "Solo se conecta a internet para descargar el pronóstico del tiempo (Open-Meteo) con la ciudad que elijas.")
                        Text("Puedes retirar los permisos cuando quieras desde los ajustes de Health Connect.")
                        Button(onClick = { finish() }) { Text("Entendido") }
                    }
                }
            }
        }
    }
}
