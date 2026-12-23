package dev.assami.signaltrack.android

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.launch

/** FCM : alertes des sentinelles. Le message « data » est affiché localement puis confirmé au serveur. */
class PushService : FirebaseMessagingService() {
    override fun onMessageReceived(message: RemoteMessage) {
        val app = applicationContext as SignalTrackApp
        val handler = app.graph.push ?: return
        val n = message.notification
        app.scope.launch {
            // Message avec bloc « notification » au premier plan : le système ne l'affiche pas, on l'affiche.
            handler.onMessage(message.data, n?.title ?: message.data["title"], n?.body ?: message.data["body"], showLocally = true)
        }
    }

    override fun onNewToken(token: String) {
        val app = applicationContext as SignalTrackApp
        app.scope.launch { registerToken(app, token) }
    }

    companion object {
        suspend fun registerToken(
            app: SignalTrackApp,
            token: String,
        ) {
            val g = app.graph
            val api = g.platform.api ?: return
            if (g.canSentinel()) runCatching { api.registerPushToken(g.thisDevice().id, "android", token) }
        }
    }
}
