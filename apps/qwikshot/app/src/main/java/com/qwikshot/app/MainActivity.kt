package com.qwikshot.app

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.format.DateFormat
import android.widget.TextView
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.ColorRes
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import com.google.android.material.slider.Slider
import com.qwikshot.app.databinding.ActivityMainBinding
import kotlin.math.roundToInt

/**
 * Control dashboard: permission status, master toggle, and live bubble settings.
 * In QwiKScan it also shows Step 3, where the Google Drive scan folder is chosen,
 * and Step 4, which sets up the "Name files with Claude" home-screen button.
 * In QwiKSnap, Step 3 is the camera permission and the flash setting.
 *
 * Every control writes straight to [QwiKShotPrefs]; the accessibility service
 * listens to the same preferences and updates the bubble as the sliders move.
 */
class MainActivity : AppCompatActivity(), SharedPreferences.OnSharedPreferenceChangeListener {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: QwiKShotPrefs
    private lateinit var sliders: List<SliderSetting>

    /** Guards against switch/slider listeners writing back values we are only displaying. */
    private var syncingUi = false

    private val serviceRunningListener: (Boolean) -> Unit = { runOnUiThread { refreshStatus() } }

    /**
     * QwiKScan: Drive's own "scan to folder" shortcut maker. Drive shows its folder
     * picker and returns a launch intent for that folder, the same result a home
     * screen launcher would get when you add Drive's scan shortcut.
     */
    private val driveFolderPicker =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode != RESULT_OK) return@registerForActivityResult
            val folder = DriveScan.parseFolderPickerResult(result.data)
            if (folder == null) {
                toast(R.string.toast_drive_folder_missing)
            } else {
                prefs.scanFolder = folder
            }
            refreshStatus()
        }

    /** QwiKScan Step 4: lets the "Claude is naming your files" notification show. */
    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    /** QwiKScan Step 4: true while the routine URL/token fields are open for changes. */
    private var editingClaude = false

    /** QwiKSnap Step 3: asks for the camera (and storage on Android 9). */
    private val cameraPermission =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
            // Denied with no rationale means "don't ask again": the system will not
            // show the dialog any more, so the button switches to App info.
            cameraBlocked = results.any { (permission, granted) ->
                !granted && !shouldShowRequestPermissionRationale(permission)
            }
            refreshStatus()
        }

    /** QwiKSnap Step 3: the permission dialog no longer appears; only App info can fix it. */
    private var cameraBlocked = false

    override fun onCreate(savedInstanceState: Bundle?) {
        // The dashboard is always dark, so force light system-bar icons regardless
        // of the phone's own light/dark setting.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        prefs = QwiKShotPrefs(this)

        applySystemBarInsets()
        setupPermissionCards()
        setupDriveCard()
        setupCameraCard()
        setupClaudeCard()
        setupMasterToggle()
        setupSliders()
        binding.versionText.text =
            getString(R.string.version_format, getString(R.string.app_name), BuildConfig.VERSION_NAME)
        showClaudeCardIfAsked(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        showClaudeCardIfAsked(intent)
    }

    override fun onStart() {
        super.onStart()
        prefs.raw.registerOnSharedPreferenceChangeListener(this)
        QwiKShotAccessibilityService.addRunningListener(serviceRunningListener)
    }

    override fun onResume() {
        super.onResume()
        // Coming back from a Settings screen is the common way permissions change.
        refreshStatus()
        syncSlidersFromPrefs()
    }

    override fun onStop() {
        QwiKShotAccessibilityService.removeRunningListener(serviceRunningListener)
        prefs.raw.unregisterOnSharedPreferenceChangeListener(this)
        super.onStop()
    }

    override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences?, key: String?) {
        // The bubble's drag-to-dismiss flips the master toggle from the service side.
        when (key) {
            QwiKShotPrefs.KEY_BUBBLE_ENABLED,
            QwiKShotPrefs.KEY_SCAN_FOLDER_URI,
            QwiKShotPrefs.KEY_LAST_RUN_AT,
            null -> refreshStatus()
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Layout
    // ---------------------------------------------------------------------------------------------

    /** Edge-to-edge (mandatory on Android 15 at targetSdk 35): pad content clear of the bars. */
    private fun applySystemBarInsets() {
        val baseBottomPadding = binding.content.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { root, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
            )
            // Top/side insets on the scroll view keep content out from under the
            // status bar. The bottom inset goes on the content instead, so it can
            // scroll behind the navigation bar yet still end fully clear of it.
            root.updatePadding(left = bars.left, top = bars.top, right = bars.right)
            binding.content.updatePadding(bottom = baseBottomPadding + bars.bottom)
            insets
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Step 1 and Step 2
    // ---------------------------------------------------------------------------------------------

    private fun setupPermissionCards() {
        binding.overlayButton.setOnClickListener { openOverlaySettings() }
        binding.accessibilityButton.setOnClickListener { openAccessibilitySettings() }
        binding.appInfoButton.setOnClickListener { openAppInfo() }
    }

    private fun openOverlaySettings() {
        val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:$packageName".toUri())
        if (!launch(intent)) openAppInfo()
    }

    private fun openAccessibilitySettings() {
        val component = ComponentName(this, QwiKShotAccessibilityService::class.java).flattenToString()
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            // Undocumented but widely honoured (AOSP, Pixel, Samsung): scrolls to and
            // highlights this app's service in the list. Ignored elsewhere, so harmless.
            putExtra(EXTRA_FRAGMENT_ARG_KEY, component)
            putExtra(EXTRA_SHOW_FRAGMENT_ARGUMENTS, Bundle().apply { putString(EXTRA_FRAGMENT_ARG_KEY, component) })
        }
        if (!launch(intent)) toast(R.string.toast_settings_unavailable)
    }

    /** App info hosts "Allow restricted settings" for sideloaded apps on Android 13+. */
    private fun openAppInfo() {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri())
        if (!launch(intent)) toast(R.string.toast_settings_unavailable)
    }

    private fun launch(intent: Intent): Boolean = try {
        startActivity(intent)
        true
    } catch (e: ActivityNotFoundException) {
        false
    } catch (e: SecurityException) {
        false
    }

    // ---------------------------------------------------------------------------------------------
    // Step 3 (QwiKScan): Google Drive
    // ---------------------------------------------------------------------------------------------

    private fun setupDriveCard() {
        binding.driveCard.isVisible = BuildConfig.DRIVE_SCAN_MODE
        // The hide delay only matters for screenshots.
        binding.delayGroup.isVisible = !BuildConfig.DRIVE_SCAN_MODE && !BuildConfig.CAMERA_MODE
        if (!BuildConfig.DRIVE_SCAN_MODE) return

        binding.driveButton.setOnClickListener {
            if (DriveScan.isDriveInstalled(this)) {
                try {
                    driveFolderPicker.launch(DriveScan.folderPickerIntent())
                } catch (e: ActivityNotFoundException) {
                    toast(R.string.toast_drive_scanner_unavailable)
                }
            } else {
                openDriveInPlayStore()
            }
        }
        binding.driveAskButton.setOnClickListener {
            prefs.scanFolder = null
            refreshStatus()
        }
    }

    private fun openDriveInPlayStore() {
        val market = Intent(Intent.ACTION_VIEW, "market://details?id=${DriveScan.DRIVE_PACKAGE}".toUri())
        val web = Intent(
            Intent.ACTION_VIEW,
            "https://play.google.com/store/apps/details?id=${DriveScan.DRIVE_PACKAGE}".toUri(),
        )
        if (!launch(market) && !launch(web)) toast(R.string.toast_settings_unavailable)
    }

    private fun refreshDriveCard() {
        if (!BuildConfig.DRIVE_SCAN_MODE) return
        val folder = prefs.scanFolder
        when {
            !DriveScan.isDriveInstalled(this) -> {
                setPill(binding.driveStatus, PillState.MISSING, R.string.status_not_installed)
                binding.driveBody.setText(R.string.drive_body_missing)
                binding.driveButton.setText(R.string.drive_button_install)
                binding.driveAskButton.isVisible = false
            }
            folder != null -> {
                setPill(binding.driveStatus, PillState.OK, R.string.status_folder_set)
                val name = folder.name?.takeIf { it.isNotBlank() } ?: getString(R.string.drive_folder_unnamed)
                binding.driveBody.text = getString(R.string.drive_body_folder, name)
                binding.driveButton.setText(R.string.drive_button_change)
                binding.driveAskButton.isVisible = true
            }
            else -> {
                setPill(binding.driveStatus, PillState.OK, R.string.status_ready)
                binding.driveBody.setText(R.string.drive_body_ask)
                binding.driveButton.setText(R.string.drive_button_choose)
                binding.driveAskButton.isVisible = false
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Step 3 (QwiKSnap): camera
    // ---------------------------------------------------------------------------------------------

    private fun setupCameraCard() {
        val card = binding.cameraCard
        card.root.isVisible = BuildConfig.CAMERA_MODE
        if (!BuildConfig.CAMERA_MODE) return

        card.cameraButton.setOnClickListener {
            if (cameraBlocked) {
                openAppInfo()
            } else {
                cameraPermission.launch(SnapPhotos.requiredPermissions)
            }
        }
        card.cameraFlashSwitch.setOnCheckedChangeListener { _, isChecked ->
            if (!syncingUi) prefs.snapFlashAuto = isChecked
        }
    }

    private fun refreshCameraCard() {
        if (!BuildConfig.CAMERA_MODE) return
        val card = binding.cameraCard
        val granted = SnapPhotos.hasPermissions(this)
        if (granted) cameraBlocked = false
        when {
            granted -> {
                setPill(card.cameraStatus, PillState.OK, R.string.status_granted)
                card.cameraBody.text =
                    getString(R.string.camera_body_ready, SnapPhotos.fileName(System.currentTimeMillis()))
            }
            cameraBlocked -> {
                setPill(card.cameraStatus, PillState.MISSING, R.string.status_missing)
                card.cameraBody.setText(R.string.camera_body_blocked)
                card.cameraButton.setText(R.string.app_info_button)
            }
            else -> {
                setPill(card.cameraStatus, PillState.MISSING, R.string.status_missing)
                card.cameraBody.setText(R.string.camera_body_missing)
                card.cameraButton.setText(R.string.camera_button_allow)
            }
        }
        card.cameraButton.isVisible = !granted
        syncingUi = true
        card.cameraFlashSwitch.isChecked = prefs.snapFlashAuto
        syncingUi = false
    }

    // ---------------------------------------------------------------------------------------------
    // Step 4 (QwiKScan): name files with Claude
    // ---------------------------------------------------------------------------------------------

    private fun setupClaudeCard() {
        binding.claudeCard.isVisible = BuildConfig.DRIVE_SCAN_MODE
        if (!BuildConfig.DRIVE_SCAN_MODE) return

        binding.claudeSaveButton.setOnClickListener { saveClaudeSetup() }
        binding.claudeRunButton.setOnClickListener { ClaudeRoutine.start(this, preview = false) }
        binding.claudePreviewButton.setOnClickListener { ClaudeRoutine.start(this, preview = true) }
        binding.claudePinButton.setOnClickListener { pinNameFilesButton() }
        binding.claudeEditButton.setOnClickListener {
            editingClaude = true
            binding.claudeUrlInput.setText(prefs.routineUrl.orEmpty())
            // The token is never shown back; paste it again only if it changed.
            binding.claudeTokenInput.setText("")
            refreshClaudeCard()
        }
        binding.claudeLastRun.setOnClickListener {
            prefs.lastRunUrl?.let { url ->
                if (!launch(Intent(Intent.ACTION_VIEW, url.toUri()))) toast(R.string.toast_settings_unavailable)
            }
        }
    }

    private fun refreshClaudeCard() {
        if (!BuildConfig.DRIVE_SCAN_MODE) return
        val setUp = prefs.isClaudeNamingSetUp
        if (setUp) {
            setPill(binding.claudeStatus, PillState.OK, R.string.status_ready)
        } else {
            setPill(binding.claudeStatus, PillState.WARN, R.string.status_not_set_up)
        }
        binding.claudeSetupGroup.isVisible = !setUp || editingClaude
        binding.claudeReadyGroup.isVisible = setUp && !editingClaude

        val lastRunAt = prefs.lastRunAtMillis
        binding.claudeLastRun.isVisible = lastRunAt > 0 && prefs.lastRunUrl != null
        if (binding.claudeLastRun.isVisible) {
            val time = DateFormat.getTimeFormat(this).format(lastRunAt)
            binding.claudeLastRun.text = getString(R.string.claude_last_run, time)
        }
    }

    private fun saveClaudeSetup() {
        val url = ClaudeRoutine.normalizeUrl(binding.claudeUrlInput.text?.toString().orEmpty())
        val typedToken = binding.claudeTokenInput.text?.toString()?.trim().orEmpty()
        // When editing, an empty token field keeps the saved token.
        val token = typedToken.ifEmpty { if (editingClaude) prefs.routineToken.orEmpty() else "" }

        binding.claudeUrlLayout.error = if (url == null) getString(R.string.claude_url_invalid) else null
        binding.claudeTokenLayout.error = if (token.isEmpty()) getString(R.string.claude_token_missing) else null
        if (url == null || token.isEmpty()) return

        prefs.routineUrl = url
        prefs.routineToken = token
        editingClaude = false
        binding.claudeTokenInput.setText("")
        refreshClaudeCard()
        askForNotificationPermission()
    }

    private fun askForNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    /** Puts a "Name files" icon on the home screen; one tap starts the Claude routine. */
    private fun pinNameFilesButton() {
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(this)) {
            toast(R.string.claude_pin_unsupported)
            return
        }
        val shortcut = ShortcutInfoCompat.Builder(this, PINNED_SHORTCUT_ID)
            .setShortLabel(getString(R.string.shortcut_name_files_short))
            .setLongLabel(getString(R.string.shortcut_name_files_long))
            .setIcon(IconCompat.createWithResource(this, R.mipmap.ic_shortcut_name_files))
            .setIntent(Intent(this, NameFilesActivity::class.java).setAction(Intent.ACTION_VIEW))
            .build()
        if (!ShortcutManagerCompat.requestPinShortcut(this, shortcut, null)) {
            toast(R.string.claude_pin_unsupported)
        }
    }

    private fun showClaudeCardIfAsked(intent: Intent?) {
        if (!BuildConfig.DRIVE_SCAN_MODE) return
        if (intent?.getBooleanExtra(EXTRA_SHOW_CLAUDE_NAMING, false) != true) return
        binding.root.post { binding.root.smoothScrollTo(0, binding.claudeCard.top) }
    }

    // ---------------------------------------------------------------------------------------------
    // Master toggle
    // ---------------------------------------------------------------------------------------------

    private fun setupMasterToggle() {
        binding.masterSwitch.setOnCheckedChangeListener { _, isChecked ->
            if (syncingUi) return@setOnCheckedChangeListener
            prefs.bubbleEnabled = isChecked
            refreshStatus()
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Status
    // ---------------------------------------------------------------------------------------------

    private fun refreshStatus() {
        val overlayGranted = Settings.canDrawOverlays(this)
        val serviceEnabled = QwiKShotAccessibilityService.isEnabledInSettings(this)
        val serviceRunning = QwiKShotAccessibilityService.isRunning

        // Step 1
        setPill(
            binding.overlayStatus,
            if (overlayGranted) PillState.OK else PillState.MISSING,
            if (overlayGranted) R.string.status_granted else R.string.status_missing,
        )
        binding.overlayButton.isEnabled = !overlayGranted
        binding.overlayButton.setText(
            if (overlayGranted) R.string.overlay_button_granted else R.string.overlay_button_grant,
        )

        // Step 2
        val serviceLabel = getString(R.string.accessibility_service_label)
        when {
            serviceRunning -> {
                setPill(binding.accessibilityStatus, PillState.OK, R.string.status_active)
                binding.accessibilityBody.setText(R.string.accessibility_body_running)
                binding.accessibilityButton.setText(R.string.accessibility_button_manage)
            }
            serviceEnabled -> {
                setPill(binding.accessibilityStatus, PillState.WARN, R.string.status_not_running)
                binding.accessibilityBody.text = getString(R.string.accessibility_body_stuck, serviceLabel)
                binding.accessibilityButton.setText(R.string.accessibility_button_enable)
            }
            else -> {
                setPill(binding.accessibilityStatus, PillState.MISSING, R.string.status_off)
                binding.accessibilityBody.text = getString(R.string.accessibility_body_off, serviceLabel)
                binding.accessibilityButton.setText(R.string.accessibility_button_enable)
            }
        }
        // Android 13+ blocks accessibility for sideloaded apps until the user allows
        // "restricted settings" from App info. Only worth showing until it works.
        val showRestrictedHelp = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !serviceRunning
        binding.restrictedHint.isVisible = showRestrictedHelp
        binding.appInfoButton.isVisible = showRestrictedHelp

        // Steps 3 and 4 (QwiKScan), Step 3 (QwiKSnap)
        refreshDriveCard()
        refreshCameraCard()
        refreshClaudeCard()

        // Master toggle
        syncingUi = true
        binding.masterSwitch.isChecked = prefs.bubbleEnabled
        binding.masterSwitch.isEnabled = serviceRunning
        syncingUi = false
        binding.masterSummary.setText(
            when {
                !serviceRunning -> R.string.master_summary_needs_service
                prefs.bubbleEnabled -> R.string.master_summary_on
                else -> R.string.master_summary_off
            },
        )
    }

    private enum class PillState(@param:ColorRes val color: Int) {
        OK(R.color.qs_status_ok),
        WARN(R.color.qs_status_warn),
        MISSING(R.color.qs_status_missing),
    }

    private fun setPill(view: TextView, state: PillState, @StringRes text: Int) {
        view.setText(text)
        view.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this, state.color))
    }

    // ---------------------------------------------------------------------------------------------
    // Sliders
    // ---------------------------------------------------------------------------------------------

    private class SliderSetting(
        val slider: Slider,
        val valueText: TextView,
        val min: Int,
        val max: Int,
        val step: Int,
        @param:StringRes val format: Int,
        val read: () -> Int,
        val write: (Int) -> Unit,
    ) {
        /** Material's Slider throws if the value is off its step grid, so always snap. */
        fun snap(value: Int): Int {
            val steps = ((value - min).toFloat() / step).roundToInt()
            return (min + steps * step).coerceIn(min, max)
        }
    }

    private fun setupSliders() {
        sliders = listOf(
            SliderSetting(
                binding.sizeSlider, binding.sizeValue,
                QwiKShotPrefs.SIZE_MIN_DP, QwiKShotPrefs.SIZE_MAX_DP, QwiKShotPrefs.SIZE_STEP_DP,
                R.string.value_dp,
                read = { prefs.bubbleSizeDp },
                write = { prefs.bubbleSizeDp = it },
            ),
            SliderSetting(
                binding.opacitySlider, binding.opacityValue,
                QwiKShotPrefs.OPACITY_MIN_PERCENT, QwiKShotPrefs.OPACITY_MAX_PERCENT,
                QwiKShotPrefs.OPACITY_STEP_PERCENT,
                R.string.value_percent,
                read = { prefs.idleOpacityPercent },
                write = { prefs.idleOpacityPercent = it },
            ),
            SliderSetting(
                binding.delaySlider, binding.delayValue,
                QwiKShotPrefs.DELAY_MIN_MS, QwiKShotPrefs.DELAY_MAX_MS, QwiKShotPrefs.DELAY_STEP_MS,
                R.string.value_ms,
                read = { prefs.hideDelayMs },
                write = { prefs.hideDelayMs = it },
            ),
        )

        sliders.forEach { setting ->
            setting.slider.valueFrom = setting.min.toFloat()
            setting.slider.valueTo = setting.max.toFloat()
            setting.slider.stepSize = setting.step.toFloat()
            setting.slider.addOnChangeListener { _, value, fromUser ->
                val intValue = value.roundToInt()
                setting.valueText.text = getString(setting.format, intValue)
                // Written on every step so the bubble resizes/fades live under the finger.
                if (fromUser && !syncingUi) setting.write(intValue)
            }
        }

        binding.resetButton.setOnClickListener {
            prefs.resetCustomization()
            syncSlidersFromPrefs()
        }
        syncSlidersFromPrefs()
    }

    private fun syncSlidersFromPrefs() {
        syncingUi = true
        sliders.forEach { setting ->
            val value = setting.snap(setting.read())
            setting.slider.value = value.toFloat()
            setting.valueText.text = getString(setting.format, value)
        }
        syncingUi = false
    }

    private fun toast(@StringRes message: Int) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    companion object {
        /** Opens the dashboard scrolled to Step 4 (from the "Name files" button before setup). */
        const val EXTRA_SHOW_CLAUDE_NAMING = "com.qwikshot.app.extra.SHOW_CLAUDE_NAMING"

        private const val PINNED_SHORTCUT_ID = "name_files_home"
        private const val EXTRA_FRAGMENT_ARG_KEY = ":settings:fragment_args_key"
        private const val EXTRA_SHOW_FRAGMENT_ARGUMENTS = ":settings:show_fragment_args"
    }
}
