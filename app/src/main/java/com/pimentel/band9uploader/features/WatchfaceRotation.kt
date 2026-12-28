package com.pimentel.band9uploader.features

import java.util.Calendar
import java.util.Locale

/**
 * Pure-Kotlin, zero-allocation watchface rotation & weekly routine engine.
 *
 * Supports three complementary routines combining:
 * - Watchfaces already installed on the Band 9 Active (instant ~50ms BLE switch)
 * - Watchfaces saved in the Watchface Studio Library (`studio:<id>`), hot-swapped through a
 *   single dedicated Dynamic Slot (`ID 96`) so users can rotate unlimited watchfaces even on
 *   the Band 9 Active's ~4-slot flash limit without losing ROM faces, 2FA (ID 78), or pinned faces.
 */
object WatchfaceRotation {

    const val STUDIO_PREFIX = "studio:"
    const val DYNAMIC_SLOT_FACE_ID = "96"
    const val TOTP_FACE_ID = "78"
    const val MIN_BATTERY_FOR_DYNAMIC_UPLOAD = 20

    fun isStudioRef(ref: String): Boolean =
        ref.startsWith(STUDIO_PREFIX) && ref.length > STUDIO_PREFIX.length

    fun studioRef(savedId: String): String = "$STUDIO_PREFIX${savedId.trim()}"

    fun extractStudioId(ref: String): String? =
        if (isStudioRef(ref)) ref.substring(STUDIO_PREFIX.length) else null

    enum class Mode(val wire: String, val label: String, val description: String) {
        CYCLE(
            wire = "CYCLE",
            label = "Rodízio",
            description = "Alterna automaticamente entre as watchfaces escolhidas nos dias e horário definidos.",
        ),
        WEEKLY(
            wire = "WEEKLY",
            label = "Por dia",
            description = "Define uma watchface fixa para cada dia da semana (Seg a Dom) no horário escolhido.",
        ),
        ROUTINES(
            wire = "ROUTINES",
            label = "Rotinas",
            description = "Regras combinando dias e horários (ex.: Trabalho às 08:00, Noite às 19:00, Fim de semana).",
        );

        companion object {
            fun fromWire(raw: String?): Mode =
                entries.firstOrNull { it.wire.equals(raw?.trim(), ignoreCase = true) } ?: CYCLE
        }
    }

    data class RoutineSlot(
        val id: String,
        val faceId: String,
        val daysMask: Int = NotificationSchedule.ALL_DAYS,
        val triggerMinutes: Int = 8 * 60,
        val enabled: Boolean = true,
    )

    data class Config(
        val enabled: Boolean = false,
        val mode: Mode = Mode.CYCLE,
        val cycleFaceIds: List<String> = emptyList(),
        val cycleDaysMask: Int = NotificationSchedule.ALL_DAYS,
        val cycleMinutes: Int = 7 * 60,
        val cycleShuffle: Boolean = false,
        val weeklyMinutes: Int = 7 * 60,
        val weeklyMap: Map<Int, String> = emptyMap(),
        val routines: List<RoutineSlot> = emptyList(),
        val autoFreeSlot: Boolean = true,
        val protectedFaceIds: Set<String> = emptySet(),
    )

    data class RuntimeState(
        val lastTriggerKey: String = "",
        val lastPoolIndex: Int = -1,
        val lastAppliedFaceId: String = "",
        val lastAppliedAtMs: Long = 0L,
        val lastDynamicStudioId: String = "",
    )

    data class BandFaceSnapshot(
        val id: String,
        val name: String,
        val isCurrent: Boolean,
        val canRemove: Boolean,
    )

    sealed class DynamicSwapPlan {
        data object AlreadyActive : DynamicSwapPlan()
        data class ActivateExistingSlot(val slotId: String) : DynamicSwapPlan()
        data class UploadToSlot(
            val slotId: String,
            val anchorFaceId: String?,
            val deleteFaceId: String?,
        ) : DynamicSwapPlan()
        data class Blocked(val reason: String) : DynamicSwapPlan()
    }

    data class CachedFace(
        val id: String,
        val name: String,
    )

    data class SwitchDecision(
        val targetFaceId: String,
        val triggerKey: String,
        val nextPoolIndex: Int,
        val reason: String,
    )

    data class NextTrigger(
        val epochMs: Long,
        val faceId: String?,
        val label: String,
    )

    val DISPLAY_WEEKDAYS: List<Pair<Int, String>> = listOf(
        Calendar.MONDAY to "Seg",
        Calendar.TUESDAY to "Ter",
        Calendar.WEDNESDAY to "Qua",
        Calendar.THURSDAY to "Qui",
        Calendar.FRIDAY to "Sex",
        Calendar.SATURDAY to "Sáb",
        Calendar.SUNDAY to "Dom",
    )

    fun dateKey(cal: Calendar): Int =
        cal.get(Calendar.YEAR) * 10000 +
            (cal.get(Calendar.MONTH) + 1) * 100 +
            cal.get(Calendar.DAY_OF_MONTH)

    fun dayShortLabel(calDayOfWeek: Int): String = when (calDayOfWeek) {
        Calendar.MONDAY -> "Seg"
        Calendar.TUESDAY -> "Ter"
        Calendar.WEDNESDAY -> "Qua"
        Calendar.THURSDAY -> "Qui"
        Calendar.FRIDAY -> "Sex"
        Calendar.SATURDAY -> "Sáb"
        Calendar.SUNDAY -> "Dom"
        else -> "?"
    }

    fun hasConfiguredTargets(config: Config): Boolean = when (config.mode) {
        Mode.CYCLE -> config.cycleFaceIds.any { it.isNotBlank() } &&
            (config.cycleDaysMask and NotificationSchedule.ALL_DAYS) != 0
        Mode.WEEKLY -> config.weeklyMap.entries.any { (day, id) ->
            day in Calendar.SUNDAY..Calendar.SATURDAY && id.isNotBlank()
        }
        Mode.ROUTINES -> config.routines.any {
            it.enabled && it.faceId.isNotBlank() && (it.daysMask and NotificationSchedule.ALL_DAYS) != 0
        }
    }

    fun referencedFaceIds(config: Config): Set<String> = when (config.mode) {
        Mode.CYCLE -> config.cycleFaceIds.filter { it.isNotBlank() }.toSet()
        Mode.WEEKLY -> config.weeklyMap.values.filter { it.isNotBlank() }.toSet()
        Mode.ROUTINES -> config.routines.filter { it.enabled && it.faceId.isNotBlank() }.map { it.faceId }.toSet()
    }

    fun usesDynamicSlot(config: Config): Boolean =
        referencedFaceIds(config).any { isStudioRef(it) }

    fun isProtectedBandFace(face: BandFaceSnapshot, config: Config): Boolean {
        if (!face.canRemove) return true
        if (face.id == TOTP_FACE_ID) return true
        if (face.name.contains("2FA", ignoreCase = true) || face.name.contains("TOTP", ignoreCase = true)) return true
        if (face.id in config.protectedFaceIds) return true
        if (face.id in referencedFaceIds(config)) return true
        return false
    }

    fun pickAnchorFaceId(bandFaces: List<BandFaceSnapshot>, faceToDeleteId: String): String? {
        val others = bandFaces.filter { it.id != faceToDeleteId }
        return others.firstOrNull { !it.canRemove }?.id ?: others.firstOrNull()?.id
    }

    /**
     * Plans a safe hot-swap of a Studio Library watchface onto [DYNAMIC_SLOT_FACE_ID] ("96").
     *
     * Guarantees:
     * - If slot 96 already holds [targetStudioId], avoids BLE upload completely (instant switch or no-op).
     * - If slot 96 holds a different face, deletes slot 96 first (switching to a safe anchor if active)
     *   to prevent firmware `DUPLICATED (2)` and active-delete failures — touching zero other slots.
     * - If slot 96 is absent and [assumeBandFull] is true (after `EXCEED_QUANTITY_LIMIT` / `LOW_STORAGE`),
     *   evicts at most 1 non-protected removable face (never ROM, 2FA ID 78, pinned, or in-routine faces)
     *   only when [Config.autoFreeSlot] is enabled.
     */
    fun planDynamicSlotSwap(
        targetStudioId: String,
        bandFaces: List<BandFaceSnapshot>,
        config: Config,
        lastDynamicStudioId: String,
        assumeBandFull: Boolean = false,
    ): DynamicSwapPlan {
        val cleanStudioId = targetStudioId.trim()
        if (cleanStudioId.isEmpty()) {
            return DynamicSwapPlan.Blocked("Watchface do Studio inválida.")
        }
        val existingSlot = bandFaces.firstOrNull { it.id == DYNAMIC_SLOT_FACE_ID }
        if (existingSlot != null) {
            if (lastDynamicStudioId == cleanStudioId) {
                return if (existingSlot.isCurrent) {
                    DynamicSwapPlan.AlreadyActive
                } else {
                    DynamicSwapPlan.ActivateExistingSlot(DYNAMIC_SLOT_FACE_ID)
                }
            }
            val anchor = if (existingSlot.isCurrent) {
                pickAnchorFaceId(bandFaces, DYNAMIC_SLOT_FACE_ID)
                    ?: return DynamicSwapPlan.Blocked("Nenhuma outra watchface disponível para alternar antes de atualizar o Slot $DYNAMIC_SLOT_FACE_ID.")
            } else {
                null
            }
            return DynamicSwapPlan.UploadToSlot(
                slotId = DYNAMIC_SLOT_FACE_ID,
                anchorFaceId = anchor,
                deleteFaceId = DYNAMIC_SLOT_FACE_ID,
            )
        }

        if (!assumeBandFull) {
            return DynamicSwapPlan.UploadToSlot(
                slotId = DYNAMIC_SLOT_FACE_ID,
                anchorFaceId = null,
                deleteFaceId = null,
            )
        }

        if (!config.autoFreeSlot) {
            return DynamicSwapPlan.Blocked(
                "Limite de watchfaces da pulseira atingido — ative 'Liberar 1 slot automaticamente' ou remova 1 face instalada."
            )
        }

        val candidates = bandFaces.filter { it.id != DYNAMIC_SLOT_FACE_ID && !isProtectedBandFace(it, config) }
        val victim = candidates.firstOrNull { !it.isCurrent } ?: candidates.firstOrNull()
            ?: return DynamicSwapPlan.Blocked(
                "Pulseira cheia e todos os slots removíveis estão protegidos (ROM, 2FA, fixados ou na rotina). Libere 1 slot manualmente."
            )

        val anchor = if (victim.isCurrent) {
            pickAnchorFaceId(bandFaces, victim.id)
                ?: return DynamicSwapPlan.Blocked("Não há outra watchface para ativar antes de liberar o slot ${victim.id}.")
        } else {
            null
        }
        return DynamicSwapPlan.UploadToSlot(
            slotId = DYNAMIC_SLOT_FACE_ID,
            anchorFaceId = anchor,
            deleteFaceId = victim.id,
        )
    }

    fun pickCycleFace(
        pool: List<String>,
        lastIndex: Int,
        currentActiveFaceId: String?,
        shuffle: Boolean,
        seed: Long,
    ): Pair<Int, String> {
        require(pool.isNotEmpty()) { "Pool cannot be empty" }
        if (pool.size == 1) return 0 to pool[0]
        if (!shuffle) {
            var idx = if (lastIndex < 0) 0 else (lastIndex + 1) % pool.size
            if (currentActiveFaceId != null && pool[idx] == currentActiveFaceId) {
                idx = (idx + 1) % pool.size
            }
            return idx to pool[idx]
        }
        val candidates = pool.indices.filter { pool[it] != currentActiveFaceId }.ifEmpty { pool.indices.toList() }
        val mixed = ((seed * 6364136223846793005L) + 1442695040888963407L) ushr 17
        val chosenIdx = candidates[(mixed % candidates.size.toLong()).toInt()]
        return chosenIdx to pool[chosenIdx]
    }

    private fun isFaceAvailable(faceId: String, installedIds: Set<String>): Boolean =
        faceId.isNotBlank() && (installedIds.isEmpty() || faceId in installedIds)

    fun evaluate(
        config: Config,
        state: RuntimeState,
        installedIds: Set<String>,
        currentActiveFaceId: String?,
        nowCal: Calendar,
        forceNow: Boolean = false,
    ): SwitchDecision? {
        if (!forceNow && !config.enabled) return null

        val todayKey = dateKey(nowCal)
        val nowMin = nowCal.get(Calendar.HOUR_OF_DAY) * 60 + nowCal.get(Calendar.MINUTE)
        val calDay = nowCal.get(Calendar.DAY_OF_WEEK)
        val todayBit = NotificationSchedule.dayBitForCalendarDay(calDay)

        return when (config.mode) {
            Mode.CYCLE -> evaluateCycle(config, state, installedIds, currentActiveFaceId, todayKey, nowMin, todayBit, nowCal.timeInMillis, forceNow)
            Mode.WEEKLY -> evaluateWeekly(config, state, installedIds, todayKey, nowMin, calDay, forceNow)
            Mode.ROUTINES -> evaluateRoutines(config, state, installedIds, todayKey, nowMin, calDay, todayBit, forceNow)
        }
    }

    private fun evaluateCycle(
        config: Config,
        state: RuntimeState,
        installedIds: Set<String>,
        currentActiveFaceId: String?,
        todayKey: Int,
        nowMin: Int,
        todayBit: Int,
        nowMs: Long,
        forceNow: Boolean,
    ): SwitchDecision? {
        val pool = config.cycleFaceIds.distinct().filter { isFaceAvailable(it, installedIds) }
        if (pool.isEmpty()) return null
        val trigMin = config.cycleMinutes.coerceIn(0, 1439)
        val mask = config.cycleDaysMask and NotificationSchedule.ALL_DAYS
        val resolvedCurrent = if (currentActiveFaceId == DYNAMIC_SLOT_FACE_ID && state.lastDynamicStudioId.isNotBlank()) {
            studioRef(state.lastDynamicStudioId)
        } else {
            currentActiveFaceId
        }
        val activeRef = resolvedCurrent?.takeIf { it.isNotBlank() } ?: state.lastAppliedFaceId.takeIf { it.isNotBlank() }

        if (!forceNow) {
            if ((mask and todayBit) == 0) return null
            if (nowMin < trigMin) return null
            val key = "CYCLE:$todayKey:$trigMin"
            if (state.lastTriggerKey == key) return null
            val seed = todayKey.toLong() * 31L + state.lastPoolIndex.toLong() + 7L
            val (nextIdx, faceId) = pickCycleFace(pool, state.lastPoolIndex, activeRef, config.cycleShuffle, seed)
            return SwitchDecision(
                targetFaceId = faceId,
                triggerKey = key,
                nextPoolIndex = nextIdx,
                reason = "Rodízio (${NotificationSchedule.formatMinutes(trigMin)})",
            )
        }

        val (nextIdx, faceId) = pickCycleFace(pool, state.lastPoolIndex, activeRef, config.cycleShuffle, nowMs)
        val key = if ((mask and todayBit) != 0 && nowMin >= trigMin) {
            "CYCLE:$todayKey:$trigMin"
        } else {
            state.lastTriggerKey
        }
        return SwitchDecision(
            targetFaceId = faceId,
            triggerKey = key,
            nextPoolIndex = nextIdx,
            reason = "Troca manual do rodízio",
        )
    }

    private fun evaluateWeekly(
        config: Config,
        state: RuntimeState,
        installedIds: Set<String>,
        todayKey: Int,
        nowMin: Int,
        calDay: Int,
        forceNow: Boolean,
    ): SwitchDecision? {
        val trigMin = config.weeklyMinutes.coerceIn(0, 1439)
        val todayTarget = config.weeklyMap[calDay]?.takeIf { isFaceAvailable(it, installedIds) }
        if (!forceNow) {
            if (todayTarget == null || nowMin < trigMin) return null
            val key = "WEEKLY:$todayKey:$trigMin:$todayTarget"
            if (state.lastTriggerKey == key) return null
            return SwitchDecision(
                targetFaceId = todayTarget,
                triggerKey = key,
                nextPoolIndex = state.lastPoolIndex,
                reason = "Agenda semanal (${dayShortLabel(calDay)} ${NotificationSchedule.formatMinutes(trigMin)})",
            )
        }

        // For manual "Aplicar agora": use today's mapping if due (or if mapped), else walk back to most recent mapped day.
        var chosenDay = calDay
        var resolved: String? = if (todayTarget != null && nowMin >= trigMin) todayTarget else null
        if (resolved == null) {
            var d = NotificationSchedule.previousCalendarDay(calDay)
            repeat(6) {
                if (resolved == null && d != 0) {
                    val candidate = config.weeklyMap[d]?.takeIf { isFaceAvailable(it, installedIds) }
                    if (candidate != null) {
                        resolved = candidate
                        chosenDay = d
                    }
                    d = NotificationSchedule.previousCalendarDay(d)
                }
            }
            if (resolved == null) {
                resolved = todayTarget
                chosenDay = calDay
            }
        }
        val target = resolved ?: return null
        val key = if (chosenDay == calDay && nowMin >= trigMin) {
            "WEEKLY:$todayKey:$trigMin:$target"
        } else {
            state.lastTriggerKey
        }
        return SwitchDecision(
            targetFaceId = target,
            triggerKey = key,
            nextPoolIndex = state.lastPoolIndex,
            reason = "Agenda semanal (${dayShortLabel(chosenDay)})",
        )
    }

    private fun evaluateRoutines(
        config: Config,
        state: RuntimeState,
        installedIds: Set<String>,
        todayKey: Int,
        nowMin: Int,
        calDay: Int,
        todayBit: Int,
        forceNow: Boolean,
    ): SwitchDecision? {
        val validSlots = config.routines.filter {
            it.enabled &&
                isFaceAvailable(it.faceId, installedIds) &&
                (it.daysMask and NotificationSchedule.ALL_DAYS) != 0
        }
        if (validSlots.isEmpty()) return null

        val dueToday = validSlots
            .filter { (it.daysMask and todayBit) != 0 && it.triggerMinutes.coerceIn(0, 1439) <= nowMin }
            .maxByOrNull { it.triggerMinutes.coerceIn(0, 1439) }

        if (dueToday != null) {
            val trigMin = dueToday.triggerMinutes.coerceIn(0, 1439)
            val key = "ROUTINE:${dueToday.id}:$todayKey:$trigMin:${dueToday.faceId}"
            if (!forceNow && state.lastTriggerKey == key) return null
            return SwitchDecision(
                targetFaceId = dueToday.faceId,
                triggerKey = key,
                nextPoolIndex = state.lastPoolIndex,
                reason = "Rotina (${dayShortLabel(calDay)} ${NotificationSchedule.formatMinutes(trigMin)})",
            )
        }

        if (!forceNow) return null

        // Manual apply before today's first slot: walk back up to 6 days to find the latest prior active slot.
        var d = NotificationSchedule.previousCalendarDay(calDay)
        repeat(6) {
            if (d != 0) {
                val bit = NotificationSchedule.dayBitForCalendarDay(d)
                val priorSlot = validSlots
                    .filter { (it.daysMask and bit) != 0 }
                    .maxByOrNull { it.triggerMinutes.coerceIn(0, 1439) }
                if (priorSlot != null) {
                    val trigMin = priorSlot.triggerMinutes.coerceIn(0, 1439)
                    return SwitchDecision(
                        targetFaceId = priorSlot.faceId,
                        triggerKey = state.lastTriggerKey,
                        nextPoolIndex = state.lastPoolIndex,
                        reason = "Rotina (${dayShortLabel(d)} ${NotificationSchedule.formatMinutes(trigMin)})",
                    )
                }
                d = NotificationSchedule.previousCalendarDay(d)
            }
        }
        return null
    }

    fun findNextTrigger(
        config: Config,
        state: RuntimeState,
        installedIds: Set<String>,
        nowCal: Calendar,
    ): NextTrigger? {
        if (!config.enabled) return null
        val nowMs = nowCal.timeInMillis

        fun candidateCalendar(dayOffset: Int, triggerMinutes: Int): Calendar {
            val clamped = triggerMinutes.coerceIn(0, 1439)
            return (nowCal.clone() as Calendar).apply {
                add(Calendar.DAY_OF_YEAR, dayOffset)
                set(Calendar.HOUR_OF_DAY, clamped / 60)
                set(Calendar.MINUTE, clamped % 60)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
        }

        fun buildLabel(dayOffset: Int, cal: Calendar, triggerMinutes: Int): String {
            val dayPrefix = when (dayOffset) {
                0 -> "Hoje"
                1 -> "Amanhã"
                else -> dayShortLabel(cal.get(Calendar.DAY_OF_WEEK))
            }
            return "$dayPrefix às ${NotificationSchedule.formatMinutes(triggerMinutes)}"
        }

        return when (config.mode) {
            Mode.CYCLE -> {
                val pool = config.cycleFaceIds.distinct().filter { isFaceAvailable(it, installedIds) }
                val mask = config.cycleDaysMask and NotificationSchedule.ALL_DAYS
                if (pool.isEmpty() || mask == 0) return null
                val trigMin = config.cycleMinutes.coerceIn(0, 1439)
                for (offset in 0..7) {
                    val cand = candidateCalendar(offset, trigMin)
                    if (cand.timeInMillis <= nowMs) continue
                    val bit = NotificationSchedule.dayBitForCalendarDay(cand.get(Calendar.DAY_OF_WEEK))
                    if ((mask and bit) != 0) {
                        val previewFace = if (config.cycleShuffle && pool.size > 1) {
                            null
                        } else {
                            pickCycleFace(
                                pool = pool,
                                lastIndex = state.lastPoolIndex,
                                currentActiveFaceId = state.lastAppliedFaceId.takeIf { it.isNotBlank() },
                                shuffle = false,
                                seed = 0L,
                            ).second
                        }
                        return NextTrigger(cand.timeInMillis, previewFace, buildLabel(offset, cand, trigMin))
                    }
                }
                null
            }
            Mode.WEEKLY -> {
                val trigMin = config.weeklyMinutes.coerceIn(0, 1439)
                for (offset in 0..7) {
                    val cand = candidateCalendar(offset, trigMin)
                    if (cand.timeInMillis <= nowMs) continue
                    val target = config.weeklyMap[cand.get(Calendar.DAY_OF_WEEK)]
                        ?.takeIf { isFaceAvailable(it, installedIds) }
                    if (target != null) {
                        return NextTrigger(cand.timeInMillis, target, buildLabel(offset, cand, trigMin))
                    }
                }
                null
            }
            Mode.ROUTINES -> {
                val validSlots = config.routines.filter {
                    it.enabled &&
                        isFaceAvailable(it.faceId, installedIds) &&
                        (it.daysMask and NotificationSchedule.ALL_DAYS) != 0
                }
                if (validSlots.isEmpty()) return null
                var best: NextTrigger? = null
                for (offset in 0..7) {
                    val dayCal = (nowCal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, offset) }
                    val bit = NotificationSchedule.dayBitForCalendarDay(dayCal.get(Calendar.DAY_OF_WEEK))
                    for (slot in validSlots) {
                        if ((slot.daysMask and bit) == 0) continue
                        val trigMin = slot.triggerMinutes.coerceIn(0, 1439)
                        val cand = candidateCalendar(offset, trigMin)
                        if (cand.timeInMillis <= nowMs) continue
                        if (best == null || cand.timeInMillis < best.epochMs) {
                            best = NextTrigger(cand.timeInMillis, slot.faceId, buildLabel(offset, cand, trigMin))
                        }
                    }
                    if (best != null) return best
                }
                null
            }
        }
    }

    fun formatConfigSummary(config: Config, faceNames: Map<String, String>): String = when (config.mode) {
        Mode.CYCLE -> {
            val count = config.cycleFaceIds.distinct().count { it.isNotBlank() }
            if (count == 0) {
                "Rodízio · nenhuma watchface selecionada"
            } else {
                val order = if (config.cycleShuffle) "aleatório" else "sequencial"
                val days = NotificationSchedule.formatDays(config.cycleDaysMask)
                val time = NotificationSchedule.formatMinutes(config.cycleMinutes)
                "Rodízio $order · $count face(s) · $days às $time"
            }
        }
        Mode.WEEKLY -> {
            val mapped = config.weeklyMap.entries.count { (d, id) ->
                d in Calendar.SUNDAY..Calendar.SATURDAY && id.isNotBlank()
            }
            if (mapped == 0) {
                "Por dia · nenhum dia configurado"
            } else {
                val time = NotificationSchedule.formatMinutes(config.weeklyMinutes)
                "Por dia da semana · $mapped/7 dia(s) · troca às $time"
            }
        }
        Mode.ROUTINES -> {
            val active = config.routines.count {
                it.enabled && it.faceId.isNotBlank() && (it.daysMask and NotificationSchedule.ALL_DAYS) != 0
            }
            if (active == 0) {
                "Rotinas · nenhuma regra ativa"
            } else {
                val sample = config.routines.firstOrNull { it.enabled && it.faceId.isNotBlank() }
                val sampleLabel = sample?.let {
                    val nm = faceNames[it.faceId]?.ifBlank { "ID ${it.faceId}" } ?: "ID ${it.faceId}"
                    " · ex.: ${NotificationSchedule.formatMinutes(it.triggerMinutes)} $nm"
                }.orEmpty()
                "Rotinas · $active regra(s) ativa(s)$sampleLabel"
            }
        }
    }

    fun formatNextTriggerSummary(
        config: Config,
        state: RuntimeState,
        installedIds: Set<String>,
        faceNames: Map<String, String>,
        nowCal: Calendar,
    ): String {
        if (!config.enabled) return "Rotação pausada · ative o botão acima para ligar."
        val next = findNextTrigger(config, state, installedIds, nowCal)
            ?: return "Nenhuma watchface instalada compatível com a rotina atual."
        val faceDesc = if (next.faceId == null) {
            "Aleatória"
        } else {
            faceNames[next.faceId]?.ifBlank { "ID ${next.faceId}" } ?: "ID ${next.faceId}"
        }
        return "Próxima troca: ${next.label} → $faceDesc"
    }

    private fun sanitizeToken(raw: String): String =
        raw.trim().replace("|", "").replace(",", "").replace("\n", "").replace("\r", "")

    fun encodeConfig(config: Config): String = buildString {
        appendLine("v=1")
        appendLine("enabled=${if (config.enabled) 1 else 0}")
        appendLine("mode=${config.mode.wire}")
        val cleanPool = config.cycleFaceIds.map(::sanitizeToken).filter { it.isNotEmpty() }.distinct()
        appendLine("cycleFaces=${cleanPool.joinToString(",")}")
        appendLine("cycleDays=${config.cycleDaysMask and NotificationSchedule.ALL_DAYS}")
        appendLine("cycleMin=${config.cycleMinutes.coerceIn(0, 1439)}")
        appendLine("cycleShuffle=${if (config.cycleShuffle) 1 else 0}")
        appendLine("weeklyMin=${config.weeklyMinutes.coerceIn(0, 1439)}")
        appendLine("autoFree=${if (config.autoFreeSlot) 1 else 0}")
        val cleanProtected = config.protectedFaceIds.map(::sanitizeToken).filter { it.isNotEmpty() }.sorted()
        appendLine("protected=${cleanProtected.joinToString(",")}")
        config.weeklyMap.entries
            .filter { (d, id) -> d in Calendar.SUNDAY..Calendar.SATURDAY && sanitizeToken(id).isNotEmpty() }
            .sortedBy { it.key }
            .forEach { (d, id) ->
                appendLine("week|$d|${sanitizeToken(id)}")
            }
        config.routines.forEach { slot ->
            val sid = sanitizeToken(slot.id).ifEmpty { "slot" }
            val fid = sanitizeToken(slot.faceId)
            if (fid.isNotEmpty()) {
                val en = if (slot.enabled) 1 else 0
                val mask = slot.daysMask and NotificationSchedule.ALL_DAYS
                val min = slot.triggerMinutes.coerceIn(0, 1439)
                appendLine("slot|$sid|$fid|$mask|$min|$en")
            }
        }
    }.trimEnd()

    fun decodeConfig(raw: String): Config {
        if (raw.isBlank()) return Config()
        var enabled = false
        var mode = Mode.CYCLE
        var cycleFaceIds: List<String> = emptyList()
        var cycleDaysMask = NotificationSchedule.ALL_DAYS
        var cycleMinutes = 7 * 60
        var cycleShuffle = false
        var weeklyMinutes = 7 * 60
        var autoFreeSlot = true
        var protectedFaceIds: Set<String> = emptySet()
        val weeklyMap = LinkedHashMap<Int, String>()
        val routines = ArrayList<RoutineSlot>()

        for (rawLine in raw.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("week|")) {
                val p = line.split('|')
                if (p.size == 3) {
                    val day = p[1].toIntOrNull()
                    val fid = p[2].trim()
                    if (day != null && day in Calendar.SUNDAY..Calendar.SATURDAY && fid.isNotEmpty()) {
                        weeklyMap[day] = fid
                    }
                }
                continue
            }
            if (line.startsWith("slot|")) {
                val p = line.split('|')
                if (p.size == 6) {
                    val sid = p[1].trim()
                    val fid = p[2].trim()
                    val mask = p[3].toIntOrNull()?.and(NotificationSchedule.ALL_DAYS)
                    val min = p[4].toIntOrNull()?.coerceIn(0, 1439)
                    val en = when (p[5]) {
                        "1" -> true
                        "0" -> false
                        else -> null
                    }
                    if (sid.isNotEmpty() && fid.isNotEmpty() && mask != null && min != null && en != null) {
                        routines.add(RoutineSlot(sid, fid, mask, min, en))
                    }
                }
                continue
            }
            val eq = line.indexOf('=')
            if (eq <= 0) continue
            val k = line.substring(0, eq).trim()
            val v = line.substring(eq + 1).trim()
            when (k) {
                "enabled" -> enabled = (v == "1")
                "mode" -> mode = Mode.fromWire(v)
                "cycleFaces" -> cycleFaceIds = v.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
                "cycleDays" -> v.toIntOrNull()?.let { cycleDaysMask = it and NotificationSchedule.ALL_DAYS }
                "cycleMin" -> v.toIntOrNull()?.let { cycleMinutes = it.coerceIn(0, 1439) }
                "cycleShuffle" -> cycleShuffle = (v == "1")
                "weeklyMin" -> v.toIntOrNull()?.let { weeklyMinutes = it.coerceIn(0, 1439) }
                "autoFree" -> autoFreeSlot = (v != "0")
                "protected" -> protectedFaceIds = v.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
            }
        }
        return Config(
            enabled = enabled,
            mode = mode,
            cycleFaceIds = cycleFaceIds,
            cycleDaysMask = cycleDaysMask,
            cycleMinutes = cycleMinutes,
            cycleShuffle = cycleShuffle,
            weeklyMinutes = weeklyMinutes,
            weeklyMap = weeklyMap,
            routines = routines,
            autoFreeSlot = autoFreeSlot,
            protectedFaceIds = protectedFaceIds,
        )
    }

    fun encodeCachedFaces(items: List<CachedFace>): String =
        items
            .filter { it.id.isNotBlank() && !it.id.contains('|') && !it.id.contains('\n') && !it.id.contains('\r') }
            .distinctBy { it.id }
            .joinToString("\n") { face ->
                val cleanName = face.name.replace("|", " ").replace("\n", " ").replace("\r", " ").trim()
                "${face.id.trim()}|$cleanName"
            }

    fun decodeCachedFaces(raw: String): List<CachedFace> {
        if (raw.isBlank()) return emptyList()
        val out = ArrayList<CachedFace>()
        for (rawLine in raw.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            val sep = line.indexOf('|')
            if (sep <= 0) continue
            val id = line.substring(0, sep).trim()
            val name = line.substring(sep + 1).trim()
            if (id.isNotEmpty()) {
                out.add(CachedFace(id, name.ifBlank { "Watchface $id" }))
            }
        }
        return out
    }
}
