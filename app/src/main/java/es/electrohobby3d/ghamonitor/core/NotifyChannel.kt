// TOOLS-GITHUB-ACTIONS-MONITOR-ANDROID - alerts without a connection: the chat the monitor already sends its alerts to, and the link that opens it.
// Copyright (C) 2026 JuanenRac (Electro Hobby 3D). GPL-3.0-or-later.
//
// The monitor sends its alerts by itself to Telegram, Discord, Slack, Matrix, MQTT or Apprise; the app has no push service of its own. What the app can do today is remember which of
// those chats the person uses and open it with one tap. Nothing is sent to that chat by the app, and no token of the monitor is ever put in the link.
package es.electrohobby3d.ghamonitor.core

import java.net.URI
import java.net.URISyntaxException

/** The chats the monitor can send alerts to; [OTHER] is any other app reached by a link (an Apprise target, a push app). */
enum class NotifyChannel(val code: String) {
    NONE(""),
    TELEGRAM("telegram"),
    DISCORD("discord"),
    SLACK("slack"),
    MATRIX("matrix"),
    OTHER("other");

    companion object {
        fun parse(code: String?): NotifyChannel = values().firstOrNull { it.code == (code ?: "") } ?: NONE
    }
}

sealed class LinkCheck {
    /** [link] is what is kept and opened: an https address, or a `tg://` link of Telegram, or "" for no link. */
    data class Good(val link: String) : LinkCheck()
    object Bad : LinkCheck()
}

object ChannelLink {
    const val MAX_LENGTH = 300

    /** Empty is allowed (the channel is only remembered). Anything else must be an https address with a host and no user or password in it, or a tg:// link; no other scheme can be opened. */
    fun check(input: String): LinkCheck {
        val text = input.trim()
        if (text.isEmpty()) return LinkCheck.Good("")
        if (text.length > MAX_LENGTH || text.any { it.code < 32 || it == ' ' }) return LinkCheck.Bad
        val uri = try {
            URI(text)
        } catch (e: URISyntaxException) {
            return LinkCheck.Bad
        }
        return when (uri.scheme?.lowercase()) {
            "https" -> if (uri.host.isNullOrEmpty() || uri.userInfo != null) LinkCheck.Bad else LinkCheck.Good(text)
            "tg" -> if (uri.rawAuthority.isNullOrEmpty() && uri.rawPath.isNullOrEmpty()) LinkCheck.Bad else LinkCheck.Good(text)
            else -> LinkCheck.Bad
        }
    }
}
