package com.softwaremchaves.entraesai

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import com.softwaremchaves.entraesai.ui.AppShell
import com.softwaremchaves.entraesai.ui.UiPrefs
import com.softwaremchaves.entraesai.ui.theme.EntraTheme
import java.time.LocalDate
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val app get() = application as EntraESaiApplication

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge() // desenha atrás das barras do sistema; o Scaffold cuida dos espaços
        val prefs = UiPrefs(this)
        setContent {
            EntraTheme { AppShell(app.repository, app.businessRepository, prefs, app.syncEngine, app.syncScheduler) }
        }
    }

    override fun onStart() {
        super.onStart()
        // A cada volta ao app: cria o seed na primeira vez e faz a virada se o mês mudou.
        lifecycleScope.launch {
            val today = LocalDate.now()
            app.repository.start(today)
            app.businessRepository.start(today)
        }
        // Sincroniza ao abrir (e ao voltar para o app); sem pareamento não faz nada. A PJ não sincroniza.
        app.syncScheduler.syncNow()
    }
}
