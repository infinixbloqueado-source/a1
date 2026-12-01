package com.meucelular.pro

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import rikka.shizuku.Shizuku
import java.io.BufferedReader
import java.io.InputStreamReader

class MainActivity : Activity() {

    private lateinit var webView: WebView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        webView = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            webViewClient = WebViewClient()
            addJavascriptInterface(AndroidBridge(), "Android")
        }

        setContentView(webView)
        webView.loadUrl("file:///android_asset/index.html")
    }

    override fun onDestroy() {
        if (::webView.isInitialized) {
            webView.removeJavascriptInterface("Android")
            webView.destroy()
        }
        super.onDestroy()
    }

    private inner class AndroidBridge {

        @JavascriptInterface
        fun openDeveloperSettings(): String {
            return try {
                runOnUiThread {
                    try {
                        startActivity(
                            Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                        )
                    } catch (_: Exception) {
                        startActivity(Intent(Settings.ACTION_SETTINGS))
                    }
                }
                "Abrindo as configurações do Android."
            } catch (e: Exception) {
                "Não foi possível abrir as configurações: ${e.message ?: "erro desconhecido"}"
            }
        }

        @JavascriptInterface
        fun runOption(id: String, requestedMode: String): String {
            val command = commandForOption(id)
                ?: return "Opção desconhecida."

            val mode = when (requestedMode.lowercase()) {
                "normal" -> "normal"
                "root" -> "root"
                "shizuku" -> "shizuku"
                "wifi" -> "wifi"
                "auto" -> detectMode()
                else -> return "Modo de execução desconhecido."
            }

            return try {
                when (mode) {
                    "root" -> runAsRoot(command)
                    "shizuku" -> runThroughShizuku(command)
                    "wifi" ->
                        "Não aplicado: esta versão ainda não implementa uma conexão ADB por Depuração Wi‑Fi."
                    "normal" ->
                        "Não aplicado: o modo Normal não tem permissão para executar este ajuste."
                    else ->
                        "Não aplicado: Auto não encontrou Root ou Shizuku disponível."
                }
            } catch (e: Exception) {
                "Falha ao tentar aplicar o ajuste: ${e.message ?: "erro desconhecido"}"
            }
        }

        private fun commandForOption(id: String): String? {
            // Lista fechada de comandos; nenhum texto recebido do JavaScript
            // é incorporado ao comando de shell.
            return when (id) {
                "anim_half" ->
                    "settings put global window_animation_scale 0.5; " +
                    "settings put global transition_animation_scale 0.5; " +
                    "settings put global animator_duration_scale 0.5"

                "anim_normal" ->
                    "settings put global window_animation_scale 1; " +
                    "settings put global transition_animation_scale 1; " +
                    "settings put global animator_duration_scale 1"

                "refresh_60" ->
                    "settings put system peak_refresh_rate 60.0; " +
                    "settings put system min_refresh_rate 60.0"

                "refresh_90" ->
                    "settings put system peak_refresh_rate 90.0; " +
                    "settings put system min_refresh_rate 90.0"

                "refresh_120" ->
                    "settings put system peak_refresh_rate 120.0; " +
                    "settings put system min_refresh_rate 120.0"

                else -> null
            }
        }

        private fun detectMode(): String {
            if (hasRootBinary()) return "root"
            if (isShizukuAuthorized()) return "shizuku"
            return "none"
        }

        private fun hasRootBinary(): Boolean {
            val knownPaths = listOf(
                "/system/bin/su",
                "/system/xbin/su",
                "/sbin/su",
                "/vendor/bin/su"
            )
            return knownPaths.any { path ->
                try {
                    java.io.File(path).exists()
                } catch (_: Exception) {
                    false
                }
            }
        }

        private fun isShizukuRunning(): Boolean {
            return try {
                Shizuku.pingBinder()
            } catch (_: Exception) {
                false
            }
        }

        private fun isShizukuAuthorized(): Boolean {
            return try {
                isShizukuRunning() &&
                    Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
            } catch (_: Exception) {
                false
            }
        }

        private fun runAsRoot(command: String): String {
            val process = Runtime.getRuntime().exec(
                arrayOf("su", "-c", command)
            )
            return readProcessResult(process, "Root")
        }

        private fun runThroughShizuku(command: String): String {
            if (!isShizukuRunning()) {
                return "Shizuku não está ativo. Inicie o serviço do Shizuku e tente novamente."
            }

            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                Shizuku.requestPermission(SHIZUKU_REQUEST_CODE)
                return "Solicitação de permissão enviada ao Shizuku. Autorize e tente novamente."
            }

            val process = Shizuku.newProcess(
                arrayOf("sh", "-c", command),
                null,
                null
            )
            return readProcessResult(process, "Shizuku")
        }

        private fun readProcessResult(process: Process, source: String): String {
            val stdout = readStream(process.inputStream)
            val stderr = readStream(process.errorStream)
            val exitCode = process.waitFor()

            return if (exitCode == 0) {
                val detail = stdout.ifBlank { "O comando terminou sem saída de texto." }
                "Comando aceito por $source. Isso não garante que o fabricante aplicou o ajuste.\n$detail"
            } else {
                val detail = stderr.ifBlank {
                    stdout.ifBlank { "O comando terminou com código $exitCode." }
                }
                "$source recusou ou não conseguiu aplicar o ajuste (código $exitCode).\n$detail"
            }
        }

        private fun readStream(stream: java.io.InputStream): String {
            return BufferedReader(InputStreamReader(stream)).use { reader ->
                reader.readText().trim()
            }
        }
    }

    private companion object {
        const val SHIZUKU_REQUEST_CODE = 4812
    }
}
