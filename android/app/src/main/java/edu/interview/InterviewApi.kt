package edu.interview
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URI
import org.json.JSONObject
class InterviewApi {
 suspend fun request(base: String, path: String, post: Boolean = false): JSONObject = withContext(Dispatchers.IO) {
  val uri = URI(base.trim().trimEnd('/'))
  require(uri.scheme in listOf("http", "https") && uri.host != null) { "请输入有效 HTTP 地址" }
  val connection = URI("${uri}$path").toURL().openConnection() as HttpURLConnection
  try {
   connection.connectTimeout = 5000; connection.readTimeout = 5000
   if (post) { connection.requestMethod = "POST"; connection.doOutput = true; connection.setRequestProperty("Content-Type", "application/json"); connection.outputStream.use { it.write("{}".toByteArray()) } }
   check(connection.responseCode in 200..299) { "HTTP ${connection.responseCode}" }
   JSONObject(connection.inputStream.bufferedReader().use { it.readText() }).also { check(it.getString("code") == "OK") { it.getString("message") } }
  } finally { connection.disconnect() }
 }
}
