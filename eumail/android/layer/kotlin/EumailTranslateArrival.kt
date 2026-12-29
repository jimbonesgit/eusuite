package com.fsck.k9.ui.messageview

import android.content.Context
import app.k9mail.legacy.di.DI
import app.k9mail.legacy.message.controller.SimpleMessagingListener
import com.fsck.k9.backend.BackendManager
import com.fsck.k9.controller.ControllerExtension
import com.fsck.k9.controller.MessagingController
import com.fsck.k9.mail.Message
import com.fsck.k9.mailstore.LocalMessage
import com.fsck.k9.mailstore.MessageViewInfoExtractorFactory
import java.util.concurrent.Executors
import net.thunderbird.core.android.account.LegacyAccountDto
import net.thunderbird.feature.mail.message.reader.api.html.MessageReaderHtmlSettingsProvider
import net.thunderbird.legacy.logging.Log

/**
 * eumail (layer file, laid by eumail/android/apply.py into legacy/ui/legacy; named in LegacyCommonAppModule's
 * "controllerExtensions"): a mail that has just come in is handed to [EumailTranslateLine.arrived] as the text its
 * view will show, so a foreign one is already translated when it is opened (2026-12-28, Jim: "Why not happen
 * background when foreign language emails received?"). Nothing is asked of the person and nothing new of any server.
 */
object EumailTranslateArrival : ControllerExtension {
    private val reading = Executors.newSingleThreadExecutor { r -> Thread(r, "eumail-translate-arrival").apply { isDaemon = true } }

    override fun init(controller: MessagingController, backendManager: BackendManager, controllerInternals: ControllerExtension.ControllerInternals) {
        controller.addListener(
            object : SimpleMessagingListener() {
                override fun synchronizeMailboxNewMessage(account: LegacyAccountDto, folderServerId: String, message: Message) {
                    val local = message as? LocalMessage ?: return
                    val context = DI.get(Context::class.java)
                    if (EumailTranslateLine.mode(context) == EumailTranslateCore.OFF) return
                    reading.execute {
                        try {
                            val whole = controller.loadMessage(account, local.folder.databaseId, local.uid)
                            val extractor = DI.get(MessageViewInfoExtractorFactory::class.java)
                                .create(DI.get(MessageReaderHtmlSettingsProvider::class.java).create())
                            val shown = extractor.extractMessageForView(whole, null, account.isOpenPgpProviderConfigured)
                            EumailTranslateLine.arrived(context, shown.text)
                        } catch (e: Throwable) { // the mail is there all the same; it is translated when opened
                            Log.e(e, "eumail translate: a mail that came in")
                        }
                    }
                }
            },
        )
    }
}
