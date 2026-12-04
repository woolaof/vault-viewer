package dev.woolaof.vault.app

import dev.woolaof.vault.core.GitHubException
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** 把异常翻成人话，并给下一步该干什么。 */
data class UserError(val title: String, val message: String, val hint: String)

object Errors {
    fun describe(error: Throwable): UserError = when (error) {
        is GitHubException -> github(error)
        is UnknownHostException -> UserError(
            "连不上 GitHub",
            "域名解析失败，手机网络可能没通，或者被拦截了。",
            "换个网络，或者把代理开到全局模式再试。",
        )
        is SocketTimeoutException -> UserError(
            "网络超时",
            "请求发出去了，GitHub 没在时间内回。",
            "换到 Wi-Fi 或稳定一点的网络再试一次。",
        )
        is SSLException -> UserError(
            "HTTPS 连接被中断",
            "证书握手没完成，常见于中间网络拦截。",
            "确认代理或 VPN 正常工作，再试一次。",
        )
        is IOException -> UserError(
            "读写失败",
            error.message ?: "本地文件读写出错。",
            "检查手机剩余空间，空间不足时同步会失败。",
        )
        else -> UserError(
            "出了点意外",
            error.message ?: error.javaClass.simpleName,
            "把这段信息发给开发者。",
        )
    }

    private fun github(error: GitHubException): UserError {
        val body = error.body
        return when (error.code) {
            401 -> UserError(
                "token 无效",
                "GitHub 不认识这个 token，可能输错、过期或被撤销了。",
                "去 GitHub 重新生成一个 fine-grained token，勾上 Contents 读写，再把仓库设置里的 token 换掉。",
            )
            403 -> if (body.contains("rate limit", ignoreCase = true)) {
                UserError(
                    "触发了 GitHub 限流",
                    "一小时内请求次数用完了。",
                    "等一小时再同步。",
                )
            } else {
                UserError(
                    "没有权限",
                    "token 能登录，但这个仓库或这项操作没授权。",
                    "检查 token 是否勾了 Contents 的读写，以及仓库所有者、名字、分支有没有写错。",
                )
            }
            404 -> UserError(
                "找不到仓库或分支",
                "按现在的设置，GitHub 查不到这个仓库或分支。",
                "核对 owner、repo、branch 三个字段；token 也要能访问这个仓库。",
            )
            409, 422 -> UserError(
                "远端刚刚又被改过",
                "同步期间远端出现了新提交，本地这次没能写上去。",
                "再点一次同步，会基于最新提交重来。",
            )
            in 500..599 -> UserError(
                "GitHub 服务端出错",
                "对方返回 ${error.code}，通常等一会儿就好。",
                "过几分钟再同步一次。",
            )
            else -> UserError(
                "GitHub 返回 ${error.code}",
                body.take(300),
                "把这段信息发给开发者。",
            )
        }
    }
}
