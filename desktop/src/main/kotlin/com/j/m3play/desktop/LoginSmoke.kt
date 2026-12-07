package com.j.m3play.desktop

import com.j.m3play.desktop.account.LoginBrowser
import org.cef.browser.CefBrowser
import org.cef.browser.CefFrame
import org.cef.handler.CefDisplayHandlerAdapter
import org.cef.handler.CefLoadHandlerAdapter
import java.awt.BorderLayout
import java.awt.Rectangle
import java.awt.Robot
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO
import javax.swing.JFrame
import javax.swing.SwingUtilities
import kotlin.system.exitProcess

/** Test automat CI: porneste browserul de login (JCEF), incarca pagina Google si face o captura. */
fun main() {
    val out = File(System.getenv("LOGIN_SHOT") ?: "shot-login.png")
    try {
        val app = LoginBrowser.ensureCef { text, p -> println("[jcef] $text ${if (p >= 0) "%.0f%%".format(p) else ""}") }
        println("[jcef] versiune: ${app.version}")
        val loaded = CountDownLatch(1)
        var title: String? = null
        lateinit var frame: JFrame
        println("[jcef] creez clientul (osr=${LoginBrowser.useOsr}) pe ${Thread.currentThread().name}")
        val client = app.createClient()
        println("[jcef] client creat")
        SwingUtilities.invokeAndWait {
            client.addLoadHandler(object : CefLoadHandlerAdapter() {
                override fun onLoadEnd(b: CefBrowser, fr: CefFrame, httpStatusCode: Int) {
                    if (fr.isMain) { println("[jcef] incarcat ${b.url} -> HTTP $httpStatusCode"); loaded.countDown() }
                }
            })
            client.addDisplayHandler(object : CefDisplayHandlerAdapter() {
                override fun onTitleChange(b: CefBrowser, t: String?) { title = t; println("[jcef] titlu: $t") }
            })
            val browser = client.createBrowser(LoginBrowser.LOGIN_URL, LoginBrowser.useOsr, false)
            println("[jcef] browser creat")
            frame = JFrame("Login test").apply {
                setSize(520, 720)
                setLocation(20, 20)
                contentPane.add(browser.uiComponent, BorderLayout.CENTER)
                isVisible = true
            }
        }
        check(loaded.await(90, TimeUnit.SECONDS)) { "pagina de login nu s-a incarcat in 90s" }
        Thread.sleep(6000)
        val cookies = LoginBrowser.collectCookies()
        println("[jcef] cookie-uri citite: ${cookies.split(';').count { it.isNotBlank() }}")
        val bounds = Rectangle(frame.locationOnScreen, frame.size)
        ImageIO.write(Robot().createScreenCapture(bounds), "png", out)
        println("[jcef] captura: ${out.absolutePath}")
        println("LOGIN_SMOKE_OK titlu=$title")
        SwingUtilities.invokeLater { frame.dispose() }
        Thread.sleep(500)
        LoginBrowser.dispose()
        exitProcess(0)
    } catch (t: Throwable) {
        t.printStackTrace()
        println("LOGIN_SMOKE_FAIL ${t.message}")
        exitProcess(1)
    }
}
