import androidx.compose.desktop.ui.tooling.preview.Preview
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.window.application
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLConnection
import java.net.URLEncoder
import java.util.*

// 定义检测结果数据类
data class CheckResult(
    val url: String,
    val protocol: String,
    val statusCode: Int,
    val contentLength: Long,
    val title: String
)

fun main() = application {
    Window(onCloseRequest = ::exitApplication, title = "URL检测工具", state = WindowState(width = 1200.dp, height = 600.dp)) {
        AppContent()
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AppContent() {
    // 状态管理
    var inputText by remember { mutableStateOf("") }
    val results = remember { mutableStateListOf<CheckResult>() }
    val scope = rememberCoroutineScope()  // 携程

    // 总体是一个列布局。
    Column(modifier = Modifier.padding(16.dp)) {
        // 输入框
        TextField( value = inputText, onValueChange = { inputText = it },
            modifier = Modifier.fillMaxWidth().height(100.dp),
            placeholder = { Text("请输入域名或IP（每行一个）") }
        )

        // 添加一个间距
        Spacer(modifier = Modifier.height(16.dp))

        // 按钮行
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            // 检测按钮
            Button( onClick = { scope.launch {
                // 用户输入 -> 过滤掉空的 -> 遍历 -->
                inputText.split("\n").filter { it.isNotBlank() }.forEach {
                    domain -> listOf("http", "https").forEach { protocol ->
                        val url = "$protocol://$domain"
                        val result = checkUrl(url)
                        results.add(result)
                    }
                }
            } } ) { Text("开始检测") }

            // 添加一个横向间距
            Spacer(modifier = Modifier.width(8.dp))

            // 访问按钮
            Button( onClick = { scope.launch { handleOpenLinks(inputText) } }) { Text("访问链接") }

            // 添加一个横向间距
            Spacer(modifier = Modifier.width(8.dp))

            // 清空页面按钮
            Button( onClick = { results.clear() } ) { Text("清空列表")}
        }

        Spacer(modifier = Modifier.height(16.dp))

        // 列表的标题行 配色：
        Row(modifier = Modifier.fillMaxWidth().padding(2.dp).background(Color(0XFFD1D1D1)), horizontalArrangement = Arrangement.SpaceBetween) {
            Column(modifier = Modifier.weight(4f)) { Text("URL", color = Color.White, fontWeight = FontWeight.Bold) }
            Column(modifier = Modifier.weight(1f)) { Text("状态码", color = Color.White, fontWeight = FontWeight.Bold) }
            Column(modifier = Modifier.weight(1f)) { Text("页面大小", color = Color.White, fontWeight = FontWeight.Bold) }
            Column(modifier = Modifier.weight(4f)) { Text("网页标题", color = Color.White, fontWeight = FontWeight.Bold) }
        }

        // 结果表格
        LazyColumn(modifier = Modifier.fillMaxWidth()) {
            // 渲染数据
            items(results) { result ->
                // 渲染每一行
                ResultRow(result = result)
                // 添加分割线
                Divider(color = Color.LightGray)
            }
        }
    }
}

@Composable
// 展示检测结果的表格
fun ResultRow(result: CheckResult) {
    // 根据状态码获取颜色
    val statusColor = when (result.statusCode) {
        in 200..299 -> Color.Green
        in 300..399 -> Color.Blue
        in 400..499 -> Color.Black
        in 500..599 -> Color.Red
        else -> Color.Gray
    }

    // 宽度填满父容器，内边距 2dp，子项横向均匀分散对齐
    Row( modifier = Modifier.fillMaxWidth().padding(2.dp), horizontalArrangement = Arrangement.SpaceBetween ) {
        // URL
        Column(modifier = Modifier.weight(4f)) {
            SelectionContainer{ Text(result.url) }
        }
        // 状态码
        Column( modifier = Modifier.weight(1f) ) {
            Text("${result.statusCode}", color = statusColor)
        }
        // 页面大小
        Column(modifier = Modifier.weight(1f)) {
            Text(formatFileSize(result.contentLength))
        }
        // 页面标题
        Column(modifier = Modifier.weight(4f)) {
            Text(result.title)
        }
    }
}

// 辅助函数：格式化文件大小
fun formatFileSize(size: Long): String {
    val units = listOf("B", "KB", "MB", "GB")
    var currentSize = size.toDouble()
    var unitIndex = 0
    while (currentSize >= 1024 && unitIndex < units.lastIndex) {
        currentSize /= 1024
        unitIndex++
    }
    return "%.2f %s".format(currentSize, units[unitIndex])
}

// 核心检测函数
suspend fun checkUrl(url: String): CheckResult = withContext(Dispatchers.IO) {
    val connection = URL(url).openConnection() as HttpURLConnection
    connection.connectTimeout = 10000
    connection.readTimeout = 10000
    connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) " +
            "AppleWebKit/537.31 (KHTML, like Gecko) Chrome/96.0.4664.92 Safari/537.31")
    try {
        // 这个 sb 框架还需要自己处理错误状态码逻辑
        val statusCode = connection.responseCode
        // 如果状态码不是 200 的话，errorStream 才是响应体。
        val inputStream = if (statusCode != 200) connection.errorStream else connection.inputStream
        val content = inputStream?.readAllBytes() ?: byteArrayOf()
        inputStream?.close()

        // 对最常见的那个云 WAF 未接入的提示进行特殊处理。
        val title = if ( statusCode == 422 && content.size == 1601 ){
            "云防护提示：站点不存在"
        // 对 301 跳转进行特殊处理
        }else if (statusCode == 301 || statusCode == 302) {
            "跳转到: " + connection.getHeaderField("Location")
        }else{
            extractTitle(content)
        }

        CheckResult(
            url = url,
            protocol = url.substringBefore(":"),
            statusCode = statusCode,
            contentLength = content.size.toLong(),
            title = title
        )
    } catch (e: Exception) {
        CheckResult(
            url = url,
            protocol = url.substringBefore(":"),
            statusCode = 0,
            contentLength = 0,
            title = e.message ?: "Unknown error"
        )
    } finally {
        connection.disconnect()
    }
}

// 解析HTML标题
fun extractTitle(content: ByteArray): String {
    val html = String(content)
    val titleStart = html.indexOf("<title>")
    val titleEnd = html.indexOf("</title>")
    if (titleStart != -1 && titleEnd != -1){
        val title = html.substring(titleStart + 7, titleEnd)
        return title.trim()
    }else{
        return "未匹配到网页title"
    }
}

// 打开链接的函数
fun handleOpenLinks(inputText: String) {
    // 分割每一行， 过滤掉空行，对每个 domain 执行
    inputText.split("\n") .filter { it.isNotBlank() } .forEach { domain ->
        domain.trim()

        val targetUrl = mutableListOf<String>()

        // 注意：一旦你的浏览器使用 https 访问成功一个网站后，那么无论加什么协议，浏览器都会将 http 跳转到 https 的，
        // 所以我这里准备一个干净的 Quake 浏览器，只用来访问 http 网站。但是很麻烦我就没搞，哈哈哈
        val httpUrl = "http://$domain"
        val httpsUrl = "https://$domain"
        val bingUrl = "https://www.bing.com/search?q=site%3A$domain"
        val bingUrl2 = "https://www.bing.com/search?q=\"$domain\""
        val fofaUrl = "https://fofa.info/result?qbase64=${URLEncoder.encode(Base64.getEncoder().encodeToString("\"$domain\"".toByteArray()), "UTF-8")}"
        val ipv4Pattern = """^((25[0-5]|2[0-4][0-9]|[01]?[0-9][0-9]?)\.){3}(25[0-5]|2[0-4][0-9]|[01]?[0-9][0-9]?)$""".toRegex()
        val condition: String = if(ipv4Pattern.matches(domain)){ "ip" }else{ "domain" }
        val hunterUrl = "https://hunter.qianxin.com/list?search=${URLEncoder.encode(Base64.getEncoder().encodeToString("${condition}=\"${domain}\"".toByteArray()), "UTF-8")}&conditions="

        targetUrl.add(httpUrl)
        targetUrl.add(httpsUrl)
        
        // 调试的时候就注销下面这三行
        targetUrl.add(bingUrl)
        targetUrl.add(bingUrl2)
        targetUrl.add(fofaUrl)
        targetUrl.add(hunterUrl)

        targetUrl.forEach { url -> Runtime.getRuntime().exec(arrayOf("open", "-a", "Google Chrome", url))}
    }
}

@Preview
@Composable
fun PreviewApp() {
    AppContent()
}
