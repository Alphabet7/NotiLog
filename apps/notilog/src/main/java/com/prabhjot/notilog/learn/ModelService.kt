package com.prabhjot.notilog.learn

import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import kotlinx.coroutines.CompletableDeferred
import java.util.concurrent.Executors

private const val LOAD = 1
private const val ASK = 2
private const val TAG = "NotiLogLearn"

/**
 * Runs the model in its own process (":model"), so its ~2 GB of memory is fully handed back the moment it's
 * done, stopping is instant even mid-answer, and a crash in it can't take notification logging down.
 */
class ModelService : Service() {
    private val work = Executors.newSingleThreadExecutor()
    private var engine: Engine? = null

    private val messenger = Messenger(Handler(Looper.getMainLooper()) { msg ->
        val text = msg.data.getString("text").orEmpty()
        val what = msg.what
        val reply = msg.replyTo
        work.execute {
            val out = Bundle()
            try {
                if (what == LOAD) {
                    engine = Engine(EngineConfig(modelPath = text, backend = Backend.CPU(), maxNumTokens = ModelLimits.MAX_TOKENS, cacheDir = ":nocache"))
                        .also { it.initialize() }
                    out.putString("text", "ok")
                } else {
                    val config = ConversationConfig(samplerConfig = SamplerConfig(topK = 1, topP = 1.0, temperature = 1.0))
                    out.putString("text", engine!!.createConversation(config).use { it.sendMessage(text).toString() })
                }
            } catch (t: Throwable) {
                Log.e(TAG, "model failed", t)
                out.putString("error", "${t.javaClass.simpleName}: ${t.message}")
            }
            try { reply.send(Message.obtain(null, what).apply { data = out }) } catch (_: Exception) { }
        }
        true
    })

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    override fun onDestroy() {
        super.onDestroy()
        Process.killProcess(Process.myPid()) // frees everything, even in the middle of an answer
    }
}

/** The worker's side of [ModelService]. */
class ModelClient(private val context: Context) {
    private val bound = CompletableDeferred<Messenger>()
    @Volatile private var waiting: CompletableDeferred<String>? = null
    private var attached = false

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) { bound.complete(Messenger(service)) }
        override fun onServiceDisconnected(name: ComponentName?) = died()
        override fun onBindingDied(name: ComponentName?) = died()
        private fun died() {
            val e = IllegalStateException("The model stopped unexpectedly")
            bound.completeExceptionally(e)
            waiting?.completeExceptionally(e)
        }
    }

    private val replies = Messenger(Handler(Looper.getMainLooper()) { msg ->
        val error = msg.data.getString("error")
        if (error != null) waiting?.completeExceptionally(IllegalStateException(error))
        else waiting?.complete(msg.data.getString("text").orEmpty())
        true
    })

    private suspend fun send(what: Int, text: String): String {
        val answer = CompletableDeferred<String>()
        waiting = answer
        bound.await().send(Message.obtain(null, what).apply { data = Bundle().apply { putString("text", text) }; replyTo = replies })
        return answer.await()
    }

    suspend fun load(path: String) {
        attached = context.bindService(Intent(context, ModelService::class.java), connection, Context.BIND_AUTO_CREATE)
        check(attached) { "Couldn't start the model" }
        send(LOAD, path)
    }

    suspend fun ask(prompt: String): String = send(ASK, prompt)

    fun close() {
        if (attached) runCatching { context.unbindService(connection) }
        attached = false
    }
}
