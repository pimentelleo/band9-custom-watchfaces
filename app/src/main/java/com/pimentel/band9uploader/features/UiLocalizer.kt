package com.pimentel.band9uploader.features

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.pimentel.band9uploader.R
import com.pimentel.band9uploader.n69.PhotoLayoutConfig
import com.pimentel.band9uploader.n69.WatchfaceThemes
import java.util.Calendar

/**
 * Android-layer UI localizer & per-app language manager.
 *
 * Pure-JVM domain classes (WatchfaceRotation, NotificationSchedule, WeatherClient,
 * PcBridgeClient, PhotoLayoutConfig, WatchfaceThemes) stay Context-free for fast unit tests
 * and PITest mutation gates, while this object resolves localized labels via Android resources
 * across all 8 supported global locales (en, pt-BR, es, fr, de, it, ru, zh-CN).
 */
object UiLocalizer {

    enum class AppLanguage(val tag: String, val nativeName: String) {
        SYSTEM("", ""),
        ENGLISH("en", "English"),
        PORTUGUESE_BR("pt-BR", "Português (Brasil)"),
        SPANISH("es", "Español"),
        FRENCH("fr", "Français"),
        GERMAN("de", "Deutsch"),
        ITALIAN("it", "Italiano"),
        RUSSIAN("ru", "Русский"),
        CHINESE_SIMPLIFIED("zh-CN", "简体中文");

        companion object {
            fun fromTag(tag: String?): AppLanguage {
                if (tag.isNullOrBlank()) return SYSTEM
                val norm = tag.replace('_', '-').lowercase()
                return entries.firstOrNull { it.tag.isNotEmpty() && it.tag.lowercase() == norm }
                    ?: entries.firstOrNull {
                        it.tag.isNotEmpty() && norm.startsWith(it.tag.substringBefore('-').lowercase())
                    }
                    ?: SYSTEM
            }
        }
    }

    fun currentAppLanguage(): AppLanguage {
        val locales = AppCompatDelegate.getApplicationLocales()
        if (locales.isEmpty) return AppLanguage.SYSTEM
        return AppLanguage.fromTag(locales.toLanguageTags().substringBefore(','))
    }

    fun languageDisplayName(context: Context, lang: AppLanguage): String =
        if (lang == AppLanguage.SYSTEM) context.getString(R.string.lang_system_default)
        else lang.nativeName

    fun applyAppLanguage(lang: AppLanguage) {
        val list = if (lang == AppLanguage.SYSTEM) {
            LocaleListCompat.getEmptyLocaleList()
        } else {
            LocaleListCompat.forLanguageTags(lang.tag)
        }
        AppCompatDelegate.setApplicationLocales(list)
    }

    fun showLanguagePickerDialog(context: Context) {
        val options = AppLanguage.entries
        val labels = options.map { languageDisplayName(context, it) }.toTypedArray()
        val currentIdx = options.indexOf(currentAppLanguage()).coerceAtLeast(0)
        MaterialAlertDialogBuilder(context, R.style.ThemeOverlay_Band9_Dialog)
            .setTitle(context.getString(R.string.lang_dialog_title))
            .setSingleChoiceItems(labels, currentIdx) { dlg, which ->
                val chosen = options[which]
                dlg.dismiss()
                if (chosen != currentAppLanguage()) {
                    applyAppLanguage(chosen)
                }
            }
            .setNegativeButton(context.getString(R.string.common_cancel), null)
            .show()
    }

    // ---- Device Picker Source Tag ----
    fun deviceSourceTag(context: Context, rawTag: String): String = when (rawTag) {
        "Conectado agora" -> context.getString(R.string.device_source_connected)
        "Pareado no Android" -> context.getString(R.string.device_source_paired)
        else -> rawTag
    }

    // ---- Weather Models ----
    fun weatherModelLabel(context: Context, model: WeatherClient.WeatherModel): String = when (model) {
        WeatherClient.WeatherModel.BEST_MATCH -> context.getString(R.string.weather_model_auto_lbl)
        WeatherClient.WeatherModel.ECMWF_IFS -> context.getString(R.string.weather_model_ecmwf_lbl)
        WeatherClient.WeatherModel.DWD_ICON -> context.getString(R.string.weather_model_icon_lbl)
        WeatherClient.WeatherModel.NOAA_GFS -> context.getString(R.string.weather_model_gfs_lbl)
        WeatherClient.WeatherModel.GEM_GLOBAL -> context.getString(R.string.weather_model_gem_lbl)
    }

    fun weatherModelDesc(context: Context, model: WeatherClient.WeatherModel): String = when (model) {
        WeatherClient.WeatherModel.BEST_MATCH -> context.getString(R.string.weather_model_auto_desc)
        WeatherClient.WeatherModel.ECMWF_IFS -> context.getString(R.string.weather_model_ecmwf_desc)
        WeatherClient.WeatherModel.DWD_ICON -> context.getString(R.string.weather_model_icon_desc)
        WeatherClient.WeatherModel.NOAA_GFS -> context.getString(R.string.weather_model_gfs_desc)
        WeatherClient.WeatherModel.GEM_GLOBAL -> context.getString(R.string.weather_model_gem_desc)
    }

    // ---- PC Bridge Modes ----
    fun pcModeLabel(context: Context, mode: PcBridgeClient.Mode): String = when (mode) {
        PcBridgeClient.Mode.AUTO -> context.getString(R.string.main_chip_pc_auto)
        PcBridgeClient.Mode.PC_MIC -> context.getString(R.string.main_chip_pc_mic)
        PcBridgeClient.Mode.PC_MEDIA -> context.getString(R.string.main_chip_pc_media)
    }

    // ---- GIF Online Search ----
    fun gifProviderKeyHint(context: Context, provider: GifOnlineClient.Provider): String = when (provider) {
        GifOnlineClient.Provider.GIPHY -> context.getString(R.string.gif_provider_giphy_hint)
        GifOnlineClient.Provider.KLIPY -> context.getString(R.string.gif_provider_klipy_hint)
    }

    fun gifMediaKindLabel(context: Context, kind: GifOnlineClient.MediaKind): String = when (kind) {
        GifOnlineClient.MediaKind.STICKERS -> context.getString(R.string.gif_kind_stickers)
        GifOnlineClient.MediaKind.GIFS -> context.getString(R.string.gif_kind_gifs)
    }

    // ---- Notification Schedule Formatting ----
    fun formatScheduleDays(context: Context, daysMask: Int): String {
        val clean = daysMask and NotificationSchedule.ALL_DAYS
        return when (clean) {
            0 -> context.getString(R.string.sched_no_days)
            NotificationSchedule.ALL_DAYS -> context.getString(R.string.alarm_daily)
            NotificationSchedule.WEEKDAYS -> context.getString(R.string.days_mon_fri)
            NotificationSchedule.WEEKENDS -> context.getString(R.string.sched_weekends)
            else -> listOf(
                NotificationSchedule.DAY_MON to R.string.day_mon_short,
                NotificationSchedule.DAY_TUE to R.string.day_tue_short,
                NotificationSchedule.DAY_WED to R.string.day_wed_short,
                NotificationSchedule.DAY_THU to R.string.day_thu_short,
                NotificationSchedule.DAY_FRI to R.string.day_fri_short,
                NotificationSchedule.DAY_SAT to R.string.day_sat_short,
                NotificationSchedule.DAY_SUN to R.string.day_sun_short,
            ).filter { (bit, _) -> (clean and bit) != 0 }
                .joinToString(", ") { (_, resId) -> context.getString(resId) }
        }
    }

    fun formatScheduleRuleSummary(context: Context, rule: NotificationSchedule.Rule): String {
        val days = formatScheduleDays(context, rule.daysMask)
        val start = NotificationSchedule.formatMinutes(rule.startMinutes)
        val end = NotificationSchedule.formatMinutes(rule.endMinutes)
        return "$days · $start–$end"
    }

    // ---- Watchface Rotation Formatting ----
    fun rotationDayShort(context: Context, calendarDay: Int): String = when (calendarDay) {
        Calendar.MONDAY -> context.getString(R.string.day_mon_short)
        Calendar.TUESDAY -> context.getString(R.string.day_tue_short)
        Calendar.WEDNESDAY -> context.getString(R.string.day_wed_short)
        Calendar.THURSDAY -> context.getString(R.string.day_thu_short)
        Calendar.FRIDAY -> context.getString(R.string.day_fri_short)
        Calendar.SATURDAY -> context.getString(R.string.day_sat_short)
        Calendar.SUNDAY -> context.getString(R.string.day_sun_short)
        else -> "?"
    }

    fun rotationModeDesc(context: Context, mode: WatchfaceRotation.Mode): String = when (mode) {
        WatchfaceRotation.Mode.CYCLE -> context.getString(R.string.rot_mode_cycle_desc)
        WatchfaceRotation.Mode.WEEKLY -> context.getString(R.string.rot_mode_weekly_desc)
        WatchfaceRotation.Mode.ROUTINES -> context.getString(R.string.rot_mode_routines_desc)
    }

    fun formatRotationConfigSummary(
        context: Context,
        config: WatchfaceRotation.Config,
        faceNames: Map<String, String> = emptyMap(),
    ): String = when (config.mode) {
        WatchfaceRotation.Mode.CYCLE -> {
            val count = config.cycleFaceIds.distinct().size
            if (count == 0) {
                context.getString(R.string.rot_summary_cycle_empty)
            } else {
                val order = context.getString(
                    if (config.cycleShuffle) R.string.rot_order_shuffle_word else R.string.rot_order_seq_word
                )
                val days = formatScheduleDays(context, config.cycleDaysMask)
                val time = NotificationSchedule.formatMinutes(config.cycleMinutes)
                context.getString(R.string.rot_summary_cycle_fmt, order, count, days, time)
            }
        }
        WatchfaceRotation.Mode.WEEKLY -> {
            val mapped = config.weeklyMap.count { it.value.isNotBlank() }
            if (mapped == 0) {
                context.getString(R.string.rot_summary_weekly_empty)
            } else {
                val time = NotificationSchedule.formatMinutes(config.weeklyMinutes)
                context.getString(R.string.rot_summary_weekly_fmt, mapped, time)
            }
        }
        WatchfaceRotation.Mode.ROUTINES -> {
            val active = config.routines.filter { it.enabled && it.faceId.isNotBlank() && it.daysMask != 0 }
            if (active.isEmpty()) {
                context.getString(R.string.rot_summary_routines_empty)
            } else {
                val first = active.firstOrNull()?.let {
                    val nm = faceNames[it.faceId].orEmpty().ifBlank { "ID ${it.faceId}" }
                    context.getString(R.string.rot_summary_example, NotificationSchedule.formatMinutes(it.triggerMinutes), nm)
                }.orEmpty()
                context.getString(R.string.rot_summary_routines_fmt, active.size, first)
            }
        }
    }

    fun formatRotationNextSummary(
        context: Context,
        config: WatchfaceRotation.Config,
        state: WatchfaceRotation.RuntimeState,
        installedIds: Set<String>,
        faceNames: Map<String, String>,
        nowCal: Calendar,
    ): String {
        if (!config.enabled) return context.getString(R.string.rot_next_paused)
        val next = WatchfaceRotation.findNextTrigger(config, state, installedIds, nowCal)
            ?: return context.getString(R.string.rot_next_none_compatible)
        val nextCal = Calendar.getInstance(nowCal.timeZone).apply { timeInMillis = next.epochMs }
        val dayPrefix = when (dayOffsetBetween(nowCal, nextCal)) {
            0 -> context.getString(R.string.rot_today)
            1 -> context.getString(R.string.rot_tomorrow)
            else -> rotationDayShort(context, nextCal.get(Calendar.DAY_OF_WEEK))
        }
        val trigMin = nextCal.get(Calendar.HOUR_OF_DAY) * 60 + nextCal.get(Calendar.MINUTE)
        val whenLabel = context.getString(R.string.rot_day_at_time, dayPrefix, NotificationSchedule.formatMinutes(trigMin))
        val faceDesc = if (next.faceId == null) {
            context.getString(R.string.rot_order_shuffle)
        } else {
            faceNames[next.faceId]?.ifBlank { "ID ${next.faceId}" } ?: "ID ${next.faceId}"
        }
        return context.getString(R.string.rot_next_fmt, whenLabel, faceDesc)
    }

    private fun dayOffsetBetween(nowCal: Calendar, targetCal: Calendar): Int {
        val a = (nowCal.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val b = (targetCal.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        return ((b.timeInMillis - a.timeInMillis) / 86_400_000L).toInt()
    }

    // ---- Watchface Studio Categories, Layouts, Weather Icons, Photo Config ----
    fun themeCategoryLabel(context: Context, cat: WatchfaceThemes.ThemeCategory): String = when (cat) {
        WatchfaceThemes.ThemeCategory.ALL -> context.getString(R.string.studio_cat_all)
        WatchfaceThemes.ThemeCategory.FAVORITES -> context.getString(R.string.studio_cat_favorites)
        WatchfaceThemes.ThemeCategory.ECO_1HZ -> context.getString(R.string.studio_cat_eco_1hz)
        WatchfaceThemes.ThemeCategory.ANALOG_WEATHER -> context.getString(R.string.studio_cat_analog_weather)
        WatchfaceThemes.ThemeCategory.MINIMAL -> context.getString(R.string.studio_cat_minimal)
        WatchfaceThemes.ThemeCategory.RETRO -> context.getString(R.string.studio_cat_retro)
        WatchfaceThemes.ThemeCategory.STAGE -> context.getString(R.string.studio_cat_stage)
        WatchfaceThemes.ThemeCategory.INSTRUMENT -> context.getString(R.string.studio_cat_instrument)
        WatchfaceThemes.ThemeCategory.ANIMATED -> context.getString(R.string.studio_cat_animated)
    }

    fun layoutModeLabel(context: Context, mode: WatchfaceThemes.LayoutMode): String = when (mode) {
        WatchfaceThemes.LayoutMode.CLASSIC_SPLIT -> context.getString(R.string.studio_layout_classic)
        WatchfaceThemes.LayoutMode.STACKED_BIG -> context.getString(R.string.studio_layout_stacked)
        WatchfaceThemes.LayoutMode.TACHOMETER_TOP -> context.getString(R.string.studio_layout_tach)
        WatchfaceThemes.LayoutMode.CHARACTER_STAGE -> context.getString(R.string.studio_layout_stage)
        WatchfaceThemes.LayoutMode.ASYMMETRIC_EDITORIAL -> context.getString(R.string.studio_layout_editorial)
        WatchfaceThemes.LayoutMode.PHOTO_CLEAN -> context.getString(R.string.studio_layout_photo_clean)
    }

    fun weatherIconStyleLabel(context: Context, st: WatchfaceThemes.WeatherIconStyle): String = when (st) {
        WatchfaceThemes.WeatherIconStyle.AUTO -> context.getString(R.string.studio_wicon_auto)
        WatchfaceThemes.WeatherIconStyle.SOLID -> context.getString(R.string.studio_wicon_solid)
        WatchfaceThemes.WeatherIconStyle.LINE_NEON -> context.getString(R.string.studio_wicon_line_neon)
        WatchfaceThemes.WeatherIconStyle.PIXEL -> context.getString(R.string.studio_wicon_pixel)
        WatchfaceThemes.WeatherIconStyle.DOT_MATRIX -> context.getString(R.string.studio_wicon_dot_matrix)
    }

    fun weatherColorModeLabel(context: Context, mode: WatchfaceThemes.WeatherColorMode): String = when (mode) {
        WatchfaceThemes.WeatherColorMode.COLORFUL -> context.getString(R.string.studio_wcolor_colorful)
        WatchfaceThemes.WeatherColorMode.MONO_INK -> context.getString(R.string.studio_wcolor_mono)
    }

    fun weatherSizePresetLabel(context: Context, sz: WatchfaceThemes.WeatherSizePreset): String = when (sz) {
        WatchfaceThemes.WeatherSizePreset.SMALL -> context.getString(R.string.studio_wsize_small)
        WatchfaceThemes.WeatherSizePreset.MEDIUM -> context.getString(R.string.studio_wsize_medium)
        WatchfaceThemes.WeatherSizePreset.LARGE -> context.getString(R.string.studio_wsize_large)
    }

    fun fitModeLabel(context: Context, m: PhotoLayoutConfig.FitMode): String = when (m) {
        PhotoLayoutConfig.FitMode.FILL -> context.getString(R.string.photo_fit_fill)
        PhotoLayoutConfig.FitMode.STAGE -> context.getString(R.string.photo_fit_stage)
        PhotoLayoutConfig.FitMode.FIT -> context.getString(R.string.photo_fit_fit)
    }

    fun backdropModeLabel(context: Context, m: PhotoLayoutConfig.BackdropMode): String = when (m) {
        PhotoLayoutConfig.BackdropMode.AUTO -> context.getString(R.string.photo_bg_auto)
        PhotoLayoutConfig.BackdropMode.BLACK -> context.getString(R.string.photo_bg_black)
        PhotoLayoutConfig.BackdropMode.WHITE -> context.getString(R.string.photo_bg_white)
        PhotoLayoutConfig.BackdropMode.THEME -> context.getString(R.string.photo_bg_theme)
        PhotoLayoutConfig.BackdropMode.CUSTOM -> context.getString(R.string.photo_bg_custom)
    }

    fun clockStyleLabel(context: Context, c: PhotoLayoutConfig.ClockStyle): String = when (c) {
        PhotoLayoutConfig.ClockStyle.COMPACT -> context.getString(R.string.photo_clock_compact)
        PhotoLayoutConfig.ClockStyle.HORIZONTAL -> context.getString(R.string.photo_clock_normal)
        PhotoLayoutConfig.ClockStyle.LARGE -> context.getString(R.string.photo_clock_large)
        PhotoLayoutConfig.ClockStyle.STACKED_XXL -> context.getString(R.string.photo_clock_xxl)
    }

    fun inkStyleLabel(context: Context, i: PhotoLayoutConfig.InkStyle): String = when (i) {
        PhotoLayoutConfig.InkStyle.WHITE -> context.getString(R.string.photo_bg_white)
        PhotoLayoutConfig.InkStyle.DARK -> context.getString(R.string.photo_ink_dark)
        PhotoLayoutConfig.InkStyle.THEME -> context.getString(R.string.photo_bg_theme)
        PhotoLayoutConfig.InkStyle.CUSTOM -> context.getString(R.string.photo_bg_custom)
    }

    fun textEffectLabel(context: Context, e: PhotoLayoutConfig.TextEffect): String = when (e) {
        PhotoLayoutConfig.TextEffect.SHADOW -> context.getString(R.string.photo_effect_shadow)
        PhotoLayoutConfig.TextEffect.OUTLINE -> context.getString(R.string.photo_effect_outline)
        PhotoLayoutConfig.TextEffect.NONE -> context.getString(R.string.photo_effect_none)
    }

    fun photoBarModeLabel(context: Context, b: PhotoLayoutConfig.PhotoBarMode): String = when (b) {
        PhotoLayoutConfig.PhotoBarMode.OFF -> context.getString(R.string.photo_bar_none)
        PhotoLayoutConfig.PhotoBarMode.SEC60 -> context.getString(R.string.photo_bar_sec60)
        PhotoLayoutConfig.PhotoBarMode.STEPS_GOAL -> context.getString(R.string.photo_bar_steps)
        PhotoLayoutConfig.PhotoBarMode.BATTERY -> context.getString(R.string.photo_bar_battery)
    }

    fun colorSwatchLabel(context: Context, s: PhotoLayoutConfig.ColorSwatch): String = when (s) {
        PhotoLayoutConfig.ColorSwatch.WHITE -> context.getString(R.string.photo_bg_white)
        PhotoLayoutConfig.ColorSwatch.DARK -> context.getString(R.string.photo_ink_dark)
        PhotoLayoutConfig.ColorSwatch.MINT -> context.getString(R.string.photo_swatch_mint)
        PhotoLayoutConfig.ColorSwatch.GOLD -> context.getString(R.string.photo_swatch_gold)
        PhotoLayoutConfig.ColorSwatch.CORAL -> context.getString(R.string.photo_swatch_coral)
        PhotoLayoutConfig.ColorSwatch.CYAN -> context.getString(R.string.photo_swatch_cyan)
        PhotoLayoutConfig.ColorSwatch.LIME -> context.getString(R.string.photo_swatch_lime)
        PhotoLayoutConfig.ColorSwatch.VIOLET -> context.getString(R.string.photo_swatch_violet)
        PhotoLayoutConfig.ColorSwatch.ORANGE -> context.getString(R.string.photo_swatch_orange)
    }

    fun scrimStyleLabel(context: Context, s: PhotoLayoutConfig.ScrimStyle): String = when (s) {
        PhotoLayoutConfig.ScrimStyle.GRADIENT -> context.getString(R.string.photo_scrim_gradient)
        PhotoLayoutConfig.ScrimStyle.CARD -> context.getString(R.string.photo_scrim_card)
        PhotoLayoutConfig.ScrimStyle.NONE -> context.getString(R.string.photo_effect_none)
    }

    fun photoPresetLabel(context: Context, p: PhotoLayoutConfig.Preset): String = when (p) {
        PhotoLayoutConfig.Preset.BOTTOM -> context.getString(R.string.photo_preset_bottom)
        PhotoLayoutConfig.Preset.TOP -> context.getString(R.string.photo_preset_top)
        PhotoLayoutConfig.Preset.EDITORIAL -> context.getString(R.string.photo_preset_editorial)
        PhotoLayoutConfig.Preset.CENTER -> context.getString(R.string.photo_preset_center)
    }

    // ---- All 55 Watchface Studio Themes & 15 Native Animations ----
    fun themeDisplayName(context: Context, theme: WatchfaceThemes.ThemeStyle): String = when (theme) {
        WatchfaceThemes.ThemeStyle.RETRO_LCD -> context.getString(R.string.theme_name_retro_lcd)
        WatchfaceThemes.ThemeStyle.MINIMAL_NOTHING -> context.getString(R.string.theme_name_minimal_nothing)
        WatchfaceThemes.ThemeStyle.CYBER_HUD -> context.getString(R.string.theme_name_cyber_hud)
        WatchfaceThemes.ThemeStyle.CRT_TERMINAL -> context.getString(R.string.theme_name_crt_terminal)
        WatchfaceThemes.ThemeStyle.GSHOCK_TACTICAL -> context.getString(R.string.theme_name_gshock_tactical)
        WatchfaceThemes.ThemeStyle.VFD_NIXIE -> context.getString(R.string.theme_name_vfd_nixie)
        WatchfaceThemes.ThemeStyle.PIXEL_ARCADE -> context.getString(R.string.theme_name_pixel_arcade)
        WatchfaceThemes.ThemeStyle.AVIATION_COCKPIT -> context.getString(R.string.theme_name_aviation_cockpit)
        WatchfaceThemes.ThemeStyle.RACING_DASH -> context.getString(R.string.theme_name_racing_dash)
        WatchfaceThemes.ThemeStyle.EINK_PAPER -> context.getString(R.string.theme_name_eink_paper)
        WatchfaceThemes.ThemeStyle.POCKET_BOT -> context.getString(R.string.theme_name_pocket_bot)
        WatchfaceThemes.ThemeStyle.PORTAL_SCIFI -> context.getString(R.string.theme_name_portal_scifi)
        WatchfaceThemes.ThemeStyle.VIRTUAL_PET -> context.getString(R.string.theme_name_virtual_pet)
        WatchfaceThemes.ThemeStyle.COMIC_POP -> context.getString(R.string.theme_name_comic_pop)
        WatchfaceThemes.ThemeStyle.FLIP_CLOCK -> context.getString(R.string.theme_name_flip_clock)
        WatchfaceThemes.ThemeStyle.CASSETTE_80S -> context.getString(R.string.theme_name_cassette_80s)
        WatchfaceThemes.ThemeStyle.APOLLO_DSKY -> context.getString(R.string.theme_name_apollo_dsky)
        WatchfaceThemes.ThemeStyle.SYNTHWAVE_80S -> context.getString(R.string.theme_name_synthwave_80s)
        WatchfaceThemes.ThemeStyle.SONAR_RADAR -> context.getString(R.string.theme_name_sonar_radar)
        WatchfaceThemes.ThemeStyle.UKIYOE_ZEN -> context.getString(R.string.theme_name_ukiyoe_zen)
        WatchfaceThemes.ThemeStyle.METRO_SWISS -> context.getString(R.string.theme_name_metro_swiss)
        WatchfaceThemes.ThemeStyle.ART_DECO -> context.getString(R.string.theme_name_art_deco)
        WatchfaceThemes.ThemeStyle.HIFI_EQ -> context.getString(R.string.theme_name_hifi_eq)
        WatchfaceThemes.ThemeStyle.MIL_COMPASS -> context.getString(R.string.theme_name_mil_compass)
        WatchfaceThemes.ThemeStyle.PIXEL_AQUARIUM -> context.getString(R.string.theme_name_pixel_aquarium)
        WatchfaceThemes.ThemeStyle.RAILWAY_CHRONO -> context.getString(R.string.theme_name_railway_chrono)
        WatchfaceThemes.ThemeStyle.OSCILLOSCOPE -> context.getString(R.string.theme_name_oscilloscope)
        WatchfaceThemes.ThemeStyle.ORBITAL_HUD -> context.getString(R.string.theme_name_orbital_hud)
        WatchfaceThemes.ThemeStyle.MATRIX_RAIN -> context.getString(R.string.theme_name_matrix_rain)
        WatchfaceThemes.ThemeStyle.VAPORWAVE_95 -> context.getString(R.string.theme_name_vaporwave_95)
        WatchfaceThemes.ThemeStyle.NORDIC_MINIMAL -> context.getString(R.string.theme_name_nordic_minimal)
        WatchfaceThemes.ThemeStyle.CHRONO_ATELIER -> context.getString(R.string.theme_name_chrono_atelier)
        WatchfaceThemes.ThemeStyle.ULTRA_ECO_1HZ -> context.getString(R.string.theme_name_ultra_eco_1hz)
        WatchfaceThemes.ThemeStyle.SYNTH_OP1 -> context.getString(R.string.theme_name_synth_op1)
        WatchfaceThemes.ThemeStyle.BOARDING_PASS -> context.getString(R.string.theme_name_boarding_pass)
        WatchfaceThemes.ThemeStyle.JDM_CLUSTER -> context.getString(R.string.theme_name_jdm_cluster)
        WatchfaceThemes.ThemeStyle.DIVER_5ATM -> context.getString(R.string.theme_name_diver_5atm)
        WatchfaceThemes.ThemeStyle.CELESTIAL_MOON -> context.getString(R.string.theme_name_celestial_moon)
        WatchfaceThemes.ThemeStyle.BRASIL_MODERN -> context.getString(R.string.theme_name_brasil_modern)
        WatchfaceThemes.ThemeStyle.CHRONO_ANALOG -> context.getString(R.string.theme_name_chrono_analog)
        WatchfaceThemes.ThemeStyle.BAUHAUS_ANALOG -> context.getString(R.string.theme_name_bauhaus_analog)
        WatchfaceThemes.ThemeStyle.PILOT_CHRONO -> context.getString(R.string.theme_name_pilot_chrono)
        WatchfaceThemes.ThemeStyle.WEATHER_HORIZON -> context.getString(R.string.theme_name_weather_horizon)
        WatchfaceThemes.ThemeStyle.SKY_MINIMAL -> context.getString(R.string.theme_name_sky_minimal)
        WatchfaceThemes.ThemeStyle.MARATONA_PRO -> context.getString(R.string.theme_name_maratona_pro)
        WatchfaceThemes.ThemeStyle.AURORA_BOREAL -> context.getString(R.string.theme_name_aurora_boreal)
        WatchfaceThemes.ThemeStyle.BOTANICA_ZEN -> context.getString(R.string.theme_name_botanica_zen)
        WatchfaceThemes.ThemeStyle.LOFI_WINDOW -> context.getString(R.string.theme_name_lofi_window)
        WatchfaceThemes.ThemeStyle.CAMERA_35MM -> context.getString(R.string.theme_name_camera_35mm)
        WatchfaceThemes.ThemeStyle.BRAUN_INDUSTRIAL -> context.getString(R.string.theme_name_braun_industrial)
        WatchfaceThemes.ThemeStyle.VINIL_TURNTABLE -> context.getString(R.string.theme_name_vinil_turntable)
        WatchfaceThemes.ThemeStyle.BLUEPRINT_CAD -> context.getString(R.string.theme_name_blueprint_cad)
        WatchfaceThemes.ThemeStyle.GAMEBOY_DMG -> context.getString(R.string.theme_name_gameboy_dmg)
        WatchfaceThemes.ThemeStyle.NEON_TOKYO -> context.getString(R.string.theme_name_neon_tokyo)
        WatchfaceThemes.ThemeStyle.VINTAGE_GAZETTE -> context.getString(R.string.theme_name_vintage_gazette)
    }

    fun themeAnimLabel(context: Context, theme: WatchfaceThemes.ThemeStyle): String = when (theme) {
        WatchfaceThemes.ThemeStyle.POCKET_BOT -> context.getString(R.string.theme_anim_pocket_bot)
        WatchfaceThemes.ThemeStyle.VIRTUAL_PET -> context.getString(R.string.theme_anim_virtual_pet)
        WatchfaceThemes.ThemeStyle.CASSETTE_80S -> context.getString(R.string.theme_anim_cassette_80s)
        WatchfaceThemes.ThemeStyle.SYNTHWAVE_80S -> context.getString(R.string.theme_anim_synthwave_80s)
        WatchfaceThemes.ThemeStyle.SONAR_RADAR -> context.getString(R.string.theme_anim_sonar_radar)
        WatchfaceThemes.ThemeStyle.HIFI_EQ -> context.getString(R.string.theme_anim_hifi_eq)
        WatchfaceThemes.ThemeStyle.PIXEL_AQUARIUM -> context.getString(R.string.theme_anim_pixel_aquarium)
        WatchfaceThemes.ThemeStyle.OSCILLOSCOPE -> context.getString(R.string.theme_anim_oscilloscope)
        WatchfaceThemes.ThemeStyle.ORBITAL_HUD -> context.getString(R.string.theme_anim_orbital_hud)
        WatchfaceThemes.ThemeStyle.JDM_CLUSTER -> context.getString(R.string.theme_anim_jdm_cluster)
        WatchfaceThemes.ThemeStyle.AURORA_BOREAL -> context.getString(R.string.theme_anim_aurora_boreal)
        WatchfaceThemes.ThemeStyle.LOFI_WINDOW -> context.getString(R.string.theme_anim_lofi_window)
        WatchfaceThemes.ThemeStyle.VINIL_TURNTABLE -> context.getString(R.string.theme_anim_vinil_turntable)
        WatchfaceThemes.ThemeStyle.GAMEBOY_DMG -> context.getString(R.string.theme_anim_gameboy_dmg)
        WatchfaceThemes.ThemeStyle.NEON_TOKYO -> context.getString(R.string.theme_anim_neon_tokyo)
        else -> if (theme.animMode == 1) context.getString(R.string.theme_anim_pocket_bot)
        else context.getString(R.string.theme_anim_virtual_pet)
    }
}
