package edu.interview
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
class InterviewModel : ViewModel() {
 var address by mutableStateOf("http://10.0.2.2:8000")
 var status by mutableStateOf("未连接")
 var session by mutableStateOf("")
 var modules by mutableStateOf("")
 var busy by mutableStateOf(false)
 private val api = InterviewApi()
 fun run(create: Boolean) { if(busy) return; busy = true
  val base = address
  viewModelScope.launch { try {
   if(create) session = api.request(base,"/api/v1/sessions",true).getJSONObject("data").getString("session_id")
   else api.request(base,"/health")
   status = "服务连接成功"
   val list = api.request(base,"/api/v1/modules").getJSONArray("data")
   modules = (0 until list.length()).joinToString("\n") { val m=list.getJSONObject(it); "${m.getString("id")} | ${m.optString("name")} | ${m.optString("development_module")} | ${m.optString("deployment")} | ${m.getString("status")}" }
  } catch(e: Exception) { status = "请求失败：${e.message}" } finally { busy = false } }
 }
}
class MainActivity : ComponentActivity() {
 override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); setContent {
  var vision by remember { mutableStateOf(false) }
  if (vision) { edu.interview.presentation.VisionAnalysisScreen { vision = false }; return@setContent }
  val model: InterviewModel = viewModel()
  MaterialTheme { Column(Modifier.fillMaxSize().padding(20.dp).verticalScroll(rememberScrollState()), verticalArrangement=Arrangement.spacedBy(12.dp)) {
   Button(onClick={vision=true}) { Text("进入视觉分析与录音") }
   Text("公务员模拟面试辅助反馈系统",style=MaterialTheme.typography.headlineSmall)
   OutlinedTextField(value=model.address,onValueChange={model.address=it},label={Text("服务端地址")},enabled=!model.busy)
   Button(onClick={model.run(false)},enabled=!model.busy){Text("测试服务连接 / 查询模块")}
   Button(onClick={model.run(true)},enabled=!model.busy){Text("创建模拟面试会话")}
   Text(model.status); Text("Session ID：${model.session}"); Text(model.modules)
  } }
 } }
}
