package com.pimentel.band9uploader.features

import java.text.Normalizer
import java.util.Locale

/**
 * Pure-JVM detector and action classifier for active VoIP call notifications from
 * Microsoft Teams and Discord on Android.
 *
 * Zero Android framework dependency so every PT-BR/EN label rule, state transition,
 * and media-screen projection is verified by both JUnit and PITest mutation testing.
 */
object VoipCallMuteParser {

    const val PKG_TEAMS = "com.microsoft.teams"
    const val PKG_DISCORD = "com.discord"

    enum class VoipApp(val displayName: String) {
        TEAMS("Teams"),
        DISCORD("Discord"),
    }

    enum class ActionKind {
        MUTE,        // Mic is currently LIVE; tapping mutes it
        UNMUTE,      // Mic is currently MUTED; tapping unmutes it
        MUTE_TOGGLE, // Ambiguous mute button label (e.g. standalone "Mudo")
        DEAFEN,      // Discord audio live; tapping deafens
        UNDEAFEN,    // Discord deafened; tapping undeafens
        HAND,        // Teams raise/lower hand
        SPEAKER,     // Speakerphone toggle
        HANGUP,      // End / disconnect call
        ANSWER,      // Incoming ringing call (not active yet)
        OTHER,
    }

    enum class MuteState {
        UNMUTED,
        MUTED,
        UNKNOWN,
    }

    data class RawAction(
        val index: Int,
        val title: String,
    )

    data class RawNotification(
        val packageName: String,
        val key: String,
        val title: String,
        val text: String,
        val isOngoing: Boolean,
        val isCallCategory: Boolean,
        val isGroupSummary: Boolean = false,
        val actions: List<RawAction> = emptyList(),
        val isAudioInCommunication: Boolean = false,
    )

    data class ActiveCall(
        val app: VoipApp,
        val packageName: String,
        val notificationKey: String,
        val callLabel: String,
        val muteState: MuteState,
        val isDeafened: Boolean,
        val muteActionIndex: Int?,
        val secondaryActionIndex: Int?, // Discord Deafen/Undeafen or Teams Hand
        val secondaryActionKind: ActionKind?,
        val speakerActionIndex: Int?,
        val actionTitles: List<String>,
    )

    data class WatchMediaProjection(
        val isPlaying: Boolean, // true = PLAYING (shows Pause button = tap to Mute); false = PAUSED (shows Play = tap to Unmute)
        val playerName: String,
        val title: String,
        val artist: String,
    )

    fun resolveApp(packageName: String): VoipApp? = when {
        packageName == PKG_TEAMS -> VoipApp.TEAMS
        packageName == PKG_DISCORD || packageName.startsWith("$PKG_DISCORD.") -> VoipApp.DISCORD
        else -> null
    }

    fun isSupportedPackage(packageName: String): Boolean = resolveApp(packageName) != null

    /**
     * Classifies a single notification action label in PT-BR or EN.
     * IMPORTANT: UNDEAFEN is checked before DEAFEN and UNMUTE before MUTE because negated
     * Portuguese/English strings contain the affirmative form as a substring
     * (e.g. "desativar mudo" contains "ativar mudo"; "unmute" contains "mute").
     */
    fun classifyAction(rawTitle: String): ActionKind {
        val t = normalizeAscii(rawTitle)
        if (t.isEmpty()) return ActionKind.OTHER

        // 1. Deafen / Undeafen (Discord)
        if (containsAny(t, UNDEAFEN_TOKENS)) return ActionKind.UNDEAFEN
        if (containsAny(t, DEAFEN_TOKENS)) return ActionKind.DEAFEN

        // 2. Unmute BEFORE Mute!
        if (containsAny(t, UNMUTE_TOKENS)) return ActionKind.UNMUTE
        if (containsAny(t, MUTE_TOKENS)) return ActionKind.MUTE
        if (t == "mudo" || t == "microfone" || t == "mic") return ActionKind.MUTE_TOGGLE

        // 3. Secondary call controls
        if (containsAny(t, HAND_TOKENS)) return ActionKind.HAND
        if (containsAny(t, SPEAKER_TOKENS)) return ActionKind.SPEAKER

        // 4. Call lifecycle buttons
        if (containsAny(t, ANSWER_TOKENS)) return ActionKind.ANSWER
        if (containsAny(t, HANGUP_TOKENS)) return ActionKind.HANGUP

        return ActionKind.OTHER
    }

    /**
     * Parses a notification from Teams/Discord into an [ActiveCall], or returns `null` if it is
     * a regular chat notification, incoming ringing alert, or non-call ongoing notification.
     */
    fun parse(input: RawNotification): ActiveCall? {
        val app = resolveApp(input.packageName) ?: return null
        if (input.isGroupSummary) return null

        var muteIdx: Int? = null
        var muteKind: ActionKind? = null
        var deafenIdx: Int? = null
        var deafenKind: ActionKind? = null
        var handIdx: Int? = null
        var speakerIdx: Int? = null
        var hasHangup = false
        var hasAnswer = false

        for (action in input.actions) {
            when (val kind = classifyAction(action.title)) {
                ActionKind.MUTE, ActionKind.UNMUTE, ActionKind.MUTE_TOGGLE -> {
                    if (muteIdx == null) {
                        muteIdx = action.index
                        muteKind = kind
                    }
                }
                ActionKind.DEAFEN, ActionKind.UNDEAFEN -> {
                    if (deafenIdx == null) {
                        deafenIdx = action.index
                        deafenKind = kind
                    }
                }
                ActionKind.HAND -> if (handIdx == null) handIdx = action.index
                ActionKind.SPEAKER -> if (speakerIdx == null) speakerIdx = action.index
                ActionKind.HANGUP -> hasHangup = true
                ActionKind.ANSWER -> hasAnswer = true
                ActionKind.OTHER -> Unit
            }
        }

        val hasActiveCallAction = muteIdx != null || deafenIdx != null || hasHangup
        // Incoming ringing call (has Answer/Accept button and no Mute/Deafen yet) -> ignore until answered
        if (hasAnswer && muteIdx == null && deafenIdx == null) return null

        val combinedText = normalizeAscii("${input.title} ${input.text}")
        val looksLikeActiveCall = when {
            hasActiveCallAction -> true
            input.isCallCategory && !hasAnswer -> true
            input.isOngoing && (input.isAudioInCommunication || containsAny(combinedText, ACTIVE_CALL_TEXT_TOKENS)) -> true
            else -> false
        }
        if (!looksLikeActiveCall) return null

        val isDeafened = deafenKind == ActionKind.UNDEAFEN
        val muteState = when (muteKind) {
            ActionKind.UNMUTE -> MuteState.MUTED
            ActionKind.MUTE -> MuteState.UNMUTED
            ActionKind.MUTE_TOGGLE -> inferMuteFromText(combinedText)
            else -> if (isDeafened) MuteState.MUTED else inferMuteFromText(combinedText)
        }

        // Secondary action for watch Next (⏭) button: Discord prefers Deafen; Teams prefers Raise Hand
        val secondaryIdx: Int?
        val secondaryKind: ActionKind?
        if (deafenIdx != null) {
            secondaryIdx = deafenIdx
            secondaryKind = deafenKind
        } else if (handIdx != null) {
            secondaryIdx = handIdx
            secondaryKind = ActionKind.HAND
        } else {
            secondaryIdx = null
            secondaryKind = null
        }

        val label = input.title.trim().ifBlank { input.text.trim() }.ifBlank { app.displayName }

        return ActiveCall(
            app = app,
            packageName = input.packageName,
            notificationKey = input.key,
            callLabel = label,
            muteState = muteState,
            isDeafened = isDeafened,
            muteActionIndex = muteIdx,
            secondaryActionIndex = secondaryIdx,
            secondaryActionKind = secondaryKind,
            speakerActionIndex = speakerIdx,
            actionTitles = input.actions.map { it.title.trim() }.filter { it.isNotEmpty() },
        )
    }

    /**
     * Resolves the effective mute boolean given a parsed call, optional optimistic override,
     * and Android's hardware `AudioManager.isMicrophoneMute` fallback.
     */
    fun resolveEffectiveMuted(
        call: ActiveCall,
        optimisticMuted: Boolean?,
        systemMicMuted: Boolean,
    ): Boolean = when (call.muteState) {
        MuteState.MUTED -> true
        MuteState.UNMUTED -> false
        MuteState.UNKNOWN -> optimisticMuted ?: systemMicMuted
    }

    /**
     * Formats the Band 9 Active Music Control display for an active Teams/Discord call.
     * - PLAYING (shows `❚❚` on band) = Microphone LIVE (tap to mute)
     * - PAUSED  (shows `▶` on band)  = Microphone MUTED (tap to unmute)
     */
    fun buildWatchMediaProjection(
        call: ActiveCall,
        effectiveMuted: Boolean,
    ): WatchMediaProjection {
        val title = when {
            call.isDeafened -> "ENSURDECIDO"
            effectiveMuted -> "MIC MUTADO"
            else -> "MIC ATIVO"
        }
        val hint = when {
            call.isDeafened -> "Ouvir"
            effectiveMuted -> "Falar"
            else -> "Mutar"
        }
        return WatchMediaProjection(
            isPlaying = !effectiveMuted && !call.isDeafened,
            playerName = call.app.displayName,
            title = title,
            artist = "${call.app.displayName} · $hint",
        )
    }

    private fun inferMuteFromText(normalizedText: String): MuteState = when {
        containsAny(normalizedText, MUTED_BODY_TOKENS) -> MuteState.MUTED
        else -> MuteState.UNKNOWN
    }

    private fun containsAny(text: String, tokens: List<String>): Boolean =
        tokens.any { text.contains(it) }

    internal fun normalizeAscii(raw: String): String {
        if (raw.isEmpty()) return ""
        val decomposed = Normalizer.normalize(raw, Normalizer.Form.NFD)
        val sb = StringBuilder(decomposed.length)
        for (ch in decomposed) {
            if (Character.getType(ch) != Character.NON_SPACING_MARK.toInt()) {
                sb.append(ch.lowercaseChar())
            }
        }
        return sb.toString().replace(Regex("\\s+"), " ").trim()
    }

    private val UNDEAFEN_TOKENS = listOf(
        "undeafen",
        "desensurdecer",
        "desativar surdez",
        "tirar surdez",
        "reativar audio",
    )

    private val DEAFEN_TOKENS = listOf(
        "deafen",
        "ensurdecer",
    )

    private val UNMUTE_TOKENS = listOf(
        "unmute",
        "desativar mudo",
        "desativar o mudo",
        "tirar do mudo",
        "desmutar",
        "desilenciar",
        "reativar som",
        "reativar microfone",
        "ativar som",
        "ativar microfone",
        "ativar mic",
        "ligar microfone",
        "turn on mic",
        "mic on",
    )

    private val MUTE_TOKENS = listOf(
        "mute",
        "ativar mudo",
        "ativar o mudo",
        "silenciar",
        "mutar",
        "desativar microfone",
        "desativar mic",
        "desligar microfone",
        "sem som",
        "sem audio",
        "turn off mic",
        "mic off",
    )

    private val HAND_TOKENS = listOf(
        "raise hand",
        "lower hand",
        "levantar a mao",
        "abaixar a mao",
        "levantar mao",
        "abaixar mao",
    )

    private val SPEAKER_TOKENS = listOf(
        "speaker",
        "viva-voz",
        "viva voz",
        "alto-falante",
        "alto falante",
    )

    private val ANSWER_TOKENS = listOf(
        "answer",
        "accept",
        "atender",
        "aceitar",
        "ingressar",
    )

    private val HANGUP_TOKENS = listOf(
        "hang up",
        "hangup",
        "end call",
        "leave",
        "disconnect",
        "desligar",
        "encerrar",
        "desconectar",
        "sair da chamada",
        "sair",
    )

    private val ACTIVE_CALL_TEXT_TOKENS = listOf(
        "conectado a voz",
        "voice connected",
        "em chamada",
        "em reuniao",
        "chamada em andamento",
        "reuniao em andamento",
        "ongoing call",
        "in a call",
        "in call",
        "call in progress",
        "meeting in progress",
    )

    private val MUTED_BODY_TOKENS = listOf(
        "microfone silenciado",
        "microfone desativado",
        "mudo ativado",
        "voce esta mudo",
        "you are muted",
        "mic muted",
        "muted",
    )
}
