package com.softwaremchaves.entraesai.ui

import android.content.Context

/** Preferências só de interface (não são dados do orçamento e não entram no backup). */
class UiPrefs(context: Context) {
    // SharedPreferences: chave-valor nativo do Android, sem dependência extra.
    private val prefs = context.getSharedPreferences("ui", Context.MODE_PRIVATE)

    /** Último perfil visto (PJ ou PF); só vale com a PJ ligada. */
    var businessSelected: Boolean
        get() = prefs.getBoolean("businessSelected", false)
        set(value) = prefs.edit().putBoolean("businessSelected", value).apply()

    var billsExpanded: Boolean
        get() = prefs.getBoolean("billsExpanded", false)
        set(value) = prefs.edit().putBoolean("billsExpanded", value).apply()
}
