package app.alfapos.shared.net

import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.okhttp.OkHttp

actual fun defaultEngine(): HttpClientEngine = OkHttp.create()
