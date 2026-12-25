package com.mototube.app

import android.app.Activity
import com.mototube.app.data.*
import com.mototube.app.ui.MotoCore
import com.mototube.app.ui.LatestRequest
import kotlinx.coroutines.*
import android.app.Instrumentation
import android.graphics.Bitmap
import android.graphics.Color
import android.opengl.EGL14.*
import android.opengl.GLES20.*
import android.opengl.GLUtils
import android.os.Bundle
import com.mototube.app.stream.*
import java.nio.ByteBuffer

// Instrumentation-only. No camera, microphone, network or user settings are needed.
class OverlayChecks : Instrumentation() {
    override fun onCreate(arguments: Bundle?) { super.onCreate(arguments); start() }
    private fun checkStageFive() {
        check(MotoCore.budget(0,1)==66 && MotoCore.reactions(7L)==5)
        check(MotoCore.milestone(50L,0)==1 && MotoCore.voice(1,0,0,3)==2)
        val isolated = object : android.content.ContextWrapper(targetContext) {
            override fun getSharedPreferences(name: String, mode: Int) =
                super.getSharedPreferences("stage5_test_"+name, mode)
        }
        val store = LocalStore(isolated)
        val profile = isolated.getSharedPreferences("MotoTube_store",0)
        val auth = isolated.getSharedPreferences("MotoTube_auth",0)
        try {
            profile.edit().putString("stream_profile","""{"streamKey":"sampleSecret","fps":24}""").apply()
            auth.edit().putString("yt_cookie","SAPISID=sampleSecret").apply()
            val loaded = store.getStreamProfile()
            check(loaded.streamKey=="sampleSecret" && loaded.fps==24)
            repeat(2) { check(AuthManager.getCookie(isolated)=="SAPISID=sampleSecret") }
            check("sampleSecret" !in profile.all.toString() && "sampleSecret" !in auth.all.toString())
            store.saveStreamProfile(loaded.copy(rememberKey=false))
            check(store.getStreamProfile().run { !rememberKey && streamKey.isEmpty() && fps==24 })
            auth.edit().putString("yt_cookie",profile.getString("stream_profile",null)).apply()
            check(AuthManager.getCookie(isolated)==null)
            Vault.clear(auth)
            check(auth.all.isEmpty())
        } finally {
            profile.edit().clear().commit()
            auth.edit().clear().commit()
        }
        val out = Diagnostics.export("2026-12-20 18:00:00 CAMERA frames=24 SAPISID=sampleSecret rtmps://private yt=LIVE")
        check(out=="MotoTubeCodex 1.6.8\nCAMERA frames=24 yt=LIVE")
        val stats = FrameStats()
        stats.sample(0,0); stats.sample(1000,30); stats.sample(2000,50)
        check("min 20 · avg 25" in stats.summary())
        check(Diagnostics.device(targetContext).contains("RAM"))
        runBlocking {
            val request = LatestRequest()
            val seen = mutableListOf<Int>()
            request.submit(this, { withContext(NonCancellable) { delay(60) }; 1 }) { seen.add(it.getOrThrow()) }
            yield()
            request.submit(this, { 2 }) { seen.add(it.getOrThrow()) }
            delay(100)
            check(seen == listOf(2))
        }
    }

    override fun onStart() {
        val result = Bundle()
        try {
            checkStageFive()
            checkMedia(targetContext.cacheDir)
            val d = eglGetDisplay(EGL_DEFAULT_DISPLAY)
            check(eglInitialize(d, null, 0, null, 0))
            val configs = arrayOfNulls<android.opengl.EGLConfig>(1)
            val attrs = intArrayOf(EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT,
                EGL_SURFACE_TYPE, EGL_PBUFFER_BIT, EGL_NONE)
            check(eglChooseConfig(d, attrs, 0, configs, 0, 1, IntArray(1), 0))
            val context = eglCreateContext(d, configs[0], EGL_NO_CONTEXT,
                intArrayOf(EGL_CONTEXT_CLIENT_VERSION, 2, EGL_NONE), 0)
            val surface = eglCreatePbufferSurface(d, configs[0],
                intArrayOf(EGL_WIDTH, 64, EGL_HEIGHT, 64, EGL_NONE), 0)
            try {
                check(eglMakeCurrent(d, surface, surface, context))
                checkFrames()
                result.putString("checks", "PASS vault, migration, opt-out, export, requests, JNI, FPS, MP4 A/V, video-only, corrupt, chat recovery, 50 theme cycles, 7 milestones, GL pixel updates and release")
            } finally {
                eglMakeCurrent(d, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT)
                eglDestroySurface(d, surface)
                eglDestroyContext(d, context)
                eglTerminate(d)
            }
            finish(Activity.RESULT_OK, result)
        } catch (e: Throwable) {
            result.putString("failure", e.stackTraceToString())
            finish(Activity.RESULT_CANCELED, result)
        }
    }

    private fun checkFrames() {
        val base = IntArray(1)
        glGenTextures(1, base, 0)
        glBindTexture(GL_TEXTURE_2D, base[0])
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
        val image = Bitmap.createBitmap(540,960,Bitmap.Config.ARGB_8888)
        val background = Bitmap.createBitmap(64,64,Bitmap.Config.ARGB_8888)
        background.eraseColor(Color.BLACK)
        GLUtils.texImage2D(GL_TEXTURE_2D, 0, background, 0)
        background.recycle()
        val fbo = IntArray(1)
        glGenFramebuffers(1, fbo, 0)
        val bytes = ByteBuffer.allocateDirect(4)
        repeat(50) { n ->
            val filter = OverlayFilter()
            filter.initGl(64,64,targetContext,64,64)
            filter.initFBOLink()
            filter.setPreviousTexId(base[0])
            filter.setScale(100f,100f)
            filter.setPosition(0f,0f)
            filter.draw() // preview may arrive before the first overlay

            fun upload(b: Bitmap) {
                check(filter.frames.publish(b))
                filter.draw()
                check(filter.frames.writable && !b.isRecycled)
                check(glGetError() == GL_NO_ERROR)
            }
            for (color in listOf(Color.RED, Color.GREEN)) {
                image.eraseColor(color)
                upload(image)
                glBindFramebuffer(GL_FRAMEBUFFER,fbo[0])
                glFramebufferTexture2D(GL_FRAMEBUFFER,GL_COLOR_ATTACHMENT0,GL_TEXTURE_2D,filter.texId,0)
                check(glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE)
                glReadPixels(32,32,1,1,GL_RGBA,GL_UNSIGNED_BYTE,bytes)
                check((bytes.get(0).toInt() and 255) == Color.red(color) &&
                    (bytes.get(1).toInt() and 255) == Color.green(color)) { "Unexpected overlay pixel at $n expected=$color r=${bytes.get(0).toInt() and 255} g=${bytes.get(1).toInt() and 255} b=${bytes.get(2).toInt() and 255} a=${bytes.get(3).toInt() and 255}" }
                glBindFramebuffer(GL_FRAMEBUFFER,0)
            }
            val theme = StreamOverlayTheme.entries[n % StreamOverlayTheme.entries.size]
            val renderer = StreamThemeRenderer(540,960)
            if (n < 7) renderer.triggerMilestone(LikeQueue.levels[n])
            val frame = checkNotNull(renderer.renderFrame(theme,theme.isWinter,false))
            upload(frame)
            check(renderer.renderFrame(theme,theme.isWinter,true) === frame)
            upload(frame)
            filter.frames.close()
            renderer.release()
            renderer.release()
            check(frame.isRecycled && renderer.renderFrame(theme,false,false) == null)
            filter.release()
        }
        image.recycle()
        glDeleteTextures(1,base,0)
        glDeleteFramebuffers(1,fbo,0)
    }
}
