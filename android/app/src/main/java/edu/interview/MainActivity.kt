package edu.interview

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import edu.interview.presentation.VisionAnalysisScreen
import kotlinx.coroutines.launch

/**
 * Presentation: 首页 ViewModel，负责服务连通性测试与会话创建。
 */
class InterviewModel : ViewModel() {
    var address by mutableStateOf("http://10.0.2.2:8000")
    var status by mutableStateOf("未连接")
    var session by mutableStateOf("")
    var modules by mutableStateOf("")
    var busy by mutableStateOf(false)

    private val api = InterviewApi()

    fun run(createSession: Boolean) {
        if (busy) return
        busy = true
        val base = address
        viewModelScope.launch {
            try {
                if (createSession) {
                    session = api.request(base, "/api/v1/sessions", post = true)
                        .getJSONObject("data")
                        .getString("session_id")
                } else {
                    api.request(base, "/health")
                }
                status = "服务连接成功"
                val list = api.request(base, "/api/v1/modules").getJSONArray("data")
                modules = (0 until list.length()).joinToString("\n") { index ->
                    val m = list.getJSONObject(index)
                    "${m.getString("id")} | ${m.optString("name")} | " +
                        "${m.optString("development_module")} | " +
                        "${m.optString("deployment")} | ${m.getString("status")}"
                }
            } catch (e: Exception) {
                status = "请求失败：${e.message}"
            } finally {
                busy = false
            }
        }
    }
}

/**
 * App: 主入口 Activity。
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            var showVision by remember { mutableStateOf(false) }
            val model: InterviewModel = viewModel()
            if (showVision) {
                VisionAnalysisScreen(initialServerUrl = model.address) { showVision = false }
            } else {
                HomeScreen(model = model, onOpenVision = { showVision = true })
            }
        }
    }
}

@Composable
private fun HomeScreen(model: InterviewModel, onOpenVision: () -> Unit) {
    MaterialTheme {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(20.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Button(onClick = onOpenVision) {
                Text("进入模拟面试实时分析")
            }
            Text("公务员模拟面试辅助反馈系统", style = MaterialTheme.typography.headlineSmall)
            OutlinedTextField(
                value = model.address,
                onValueChange = { model.address = it },
                label = { Text("服务端地址") },
                enabled = !model.busy
            )
            Button(onClick = { model.run(false) }, enabled = !model.busy) {
                Text("测试服务连接 / 查询模块")
            }
            Button(onClick = { model.run(true) }, enabled = !model.busy) {
                Text("创建模拟面试会话")
            }
            Text(model.status)
            Text("Session ID：${model.session}")
            Text(model.modules)
        }
    }
}
