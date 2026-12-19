package ge.natik.carhome

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.ContentUris
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.roundToInt

class MainActivity : Activity() {

    private lateinit var prefs: SharedPreferences
    private lateinit var video: VideoBackground
    private lateinit var music: Music
    private lateinit var car: CarData
    private val handler = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()

    private lateinit var clockText: TextView
    private lateinit var dateText: TextView
    private lateinit var weatherIcon: TextView
    private lateinit var weatherTemp: TextView
    private lateinit var weatherDesc: TextView
    private lateinit var weatherExtra: TextView
    private lateinit var musicTitle: TextView
    private lateinit var musicArtist: TextView
    private lateinit var musicHint: TextView
    private lateinit var playButton: TextView
    private lateinit var carRange: TextView
    private lateinit var carFuel: TextView
    private lateinit var carOdo: TextView
    private lateinit var carOutside: TextView
    private lateinit var carHint: TextView
    private lateinit var dock: LinearLayout

    private val ru = Locale("ru")
    private val timeFmt = SimpleDateFormat("HH:mm", ru)
    private val dateFmt = SimpleDateFormat("EEEE, d MMMM", ru)
    private var lastWeather = 0L
    private var weatherNow: Double? = null
    private lateinit var content: LinearLayout
    private var insetBottom = 0
    private var insetTop = 0
    private var insetLeft = 0
    private var insetRight = 0
    private var tickCount = 0

    private val ticker = object : Runnable {
        override fun run() {
            tick()
            handler.postDelayed(this, 1000)
        }
    }

    // ---------- жизненный цикл ----------

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("carhome", MODE_PRIVATE)
        car = CarData(this)
        music = Music(this) { title, artist, playing -> showMusic(title, artist, playing) }
        setContentView(buildUi())
        loadVideo()
        refreshDock()
        askCarPermission()
        car.connect()
    }

    override fun onResume() {
        super.onResume()
        video.resume()
        music.start()
        handler.removeCallbacks(ticker)
        handler.post(ticker)
    }

    override fun onPause() {
        super.onPause()
        video.pause()
        music.stop()
        handler.removeCallbacks(ticker)
    }

    override fun onDestroy() {
        super.onDestroy()
        video.release()
        car.disconnect()
        io.shutdown()
    }

    private fun tick() {
        val now = Date()
        clockText.text = timeFmt.format(now)
        dateText.text = dateFmt.format(now).replaceFirstChar { it.titlecase(ru) }
        if (tickCount % 5 == 0) updateCar()
        if (System.currentTimeMillis() - lastWeather > WEATHER_EVERY) updateWeather()
        tickCount++
    }

    // ---------- интерфейс ----------

    private fun buildUi(): View {
        val root = FrameLayout(this)
        root.setBackgroundColor(Color.BLACK)

        video = VideoBackground(this)
        video.onError = { msg -> runOnUiThread { toast(msg) } }
        root.addView(video, FrameLayout.LayoutParams(MATCH, MATCH))

        val shade = View(this)
        shade.background = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(0x99000000.toInt(), 0x22000000, 0x88000000.toInt()),
        )
        root.addView(shade, FrameLayout.LayoutParams(MATCH, MATCH))

        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        root.addView(content, FrameLayout.LayoutParams(MATCH, MATCH))
        // Системные панели Flyme (климат снизу, статус сверху) рисуются поверх окна.
        // Берём их размеры у системы и отодвигаем содержимое.
        root.setOnApplyWindowInsetsListener { _, insets ->
            @Suppress("DEPRECATION")
            run {
                insetTop = insets.systemWindowInsetTop
                insetBottom = insets.systemWindowInsetBottom
                insetLeft = insets.systemWindowInsetLeft
                insetRight = insets.systemWindowInsetRight
            }
            applyPadding()
            insets
        }
        applyPadding()

        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        content.addView(top, LinearLayout.LayoutParams(MATCH, 0, 1f))

        // Левая колонка: часы, дата, погода
        val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        top.addView(left, LinearLayout.LayoutParams(0, MATCH, 1.15f))

        clockText = label(88f).apply { typeface = Typeface.create("sans-serif-light", Typeface.NORMAL) }
        dateText = label(24f, alpha = 0.9f)
        left.addView(clockText)
        left.addView(dateText)
        left.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))

        val weatherCard = glass()
        val wRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        weatherIcon = label(52f)
        val wCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), 0, 0, 0)
        }
        weatherTemp = label(40f, bold = true).apply { text = "—" }
        weatherDesc = label(18f, alpha = 0.9f).apply { text = "Загружаю погоду…" }
        wCol.addView(weatherTemp)
        wCol.addView(weatherDesc)
        wRow.addView(weatherIcon)
        wRow.addView(wCol)
        weatherExtra = label(15f, alpha = 0.75f).apply { setPadding(0, dp(8), 0, 0) }
        weatherCard.addView(wRow)
        weatherCard.addView(weatherExtra)
        weatherCard.setOnClickListener { askCity() }
        left.addView(weatherCard, LinearLayout.LayoutParams(WRAP, WRAP))

        top.addView(View(this), LinearLayout.LayoutParams(dp(24), 1))

        // Правая колонка: музыка, машина
        val right = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        top.addView(right, LinearLayout.LayoutParams(0, MATCH, 1f))

        val musicCard = glass()
        musicCard.addView(caption("СЕЙЧАС ИГРАЕТ"))
        musicTitle = label(22f, bold = true).apply {
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.END
            text = "Ничего не играет"
        }
        musicArtist = label(16f, alpha = 0.8f).apply {
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.END
        }
        musicHint = label(13f, alpha = 0.6f).apply {
            text = "Нажмите сюда, чтобы видеть названия треков"
            visibility = View.GONE
        }
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        controls.addView(button("⏮") { music.prev() })
        playButton = button("▶") { music.playPause() }
        controls.addView(playButton)
        controls.addView(button("⏭") { music.next() })
        musicCard.addView(musicTitle)
        musicCard.addView(musicArtist)
        musicCard.addView(musicHint)
        musicCard.addView(controls)
        musicCard.setOnClickListener { if (!music.hasAccess) openNotificationAccess() }
        right.addView(musicCard, LinearLayout.LayoutParams(MATCH, WRAP))

        right.addView(View(this), LinearLayout.LayoutParams(1, dp(16)))

        val carCard = glass()
        carCard.addView(caption("МАШИНА"))
        val row1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        carRange = tile(row1, "Запас хода")
        carFuel = tile(row1, "Топливо")
        carOdo = tile(row2, "В баке")
        carOutside = tile(row2, "За бортом")
        carHint = label(13f, alpha = 0.6f).apply {
            text = "Прошивка не отдаёт данные машины"
            visibility = View.GONE
        }
        carCard.addView(row1)
        carCard.addView(row2)
        carCard.addView(carHint)
        right.addView(carCard, LinearLayout.LayoutParams(MATCH, WRAP))

        // Нижняя панель с ярлыками
        dock = glass().apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        content.addView(dock, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(18) })

        clockText.setOnLongClickListener { openSettings(); true }
        return root
    }

    private fun label(sp: Float, bold: Boolean = false, alpha: Float = 1f): TextView = TextView(this).apply {
        textSize = sp
        setTextColor(Color.WHITE)
        this.alpha = alpha
        if (bold) setTypeface(typeface, Typeface.BOLD)
        setShadowLayer(dp(6).toFloat(), 0f, dp(1).toFloat(), 0x99000000.toInt())
    }

    private fun caption(t: String) = label(13f, bold = true, alpha = 0.65f).apply {
        text = t
        letterSpacing = 0.12f
        setPadding(0, 0, 0, dp(8))
    }

    private fun button(t: String, action: () -> Unit) = label(30f).apply {
        text = t
        setPadding(dp(4), dp(8), dp(28), dp(4))
        isClickable = true
        setOnClickListener { action() }
    }

    private fun tile(parent: LinearLayout, cap: String): TextView {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(6), dp(12), dp(6))
        }
        val value = label(26f, bold = true).apply { text = "—" }
        val caption = label(13f, alpha = 0.65f).apply { text = cap }
        value.tag = caption
        box.addView(value)
        box.addView(caption)
        parent.addView(box, LinearLayout.LayoutParams(0, WRAP, 1f))
        return value
    }

    private fun glass() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(22), dp(18), dp(22), dp(18))
        background = GradientDrawable().apply {
            setColor(0x66000000)
            cornerRadius = dp(24).toFloat()
            setStroke(dp(1), 0x33FFFFFF)
        }
    }

    // ---------- ярлыки приложений ----------

    private fun refreshDock() {
        dock.removeAllViews()
        for (i in 0 until SLOTS) {
            val pkg = prefs.getString("slot$i", null)
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(6), dp(4), dp(6), dp(4))
            }
            val name = label(13f, alpha = 0.85f).apply {
                gravity = Gravity.CENTER
                setSingleLine()
                ellipsize = TextUtils.TruncateAt.END
            }
            var installed = false
            if (pkg != null) {
                try {
                    val ai = packageManager.getApplicationInfo(pkg, 0)
                    val icon = ImageView(this)
                    icon.setImageDrawable(packageManager.getApplicationIcon(ai))
                    cell.addView(icon, LinearLayout.LayoutParams(dp(56), dp(56)))
                    name.text = packageManager.getApplicationLabel(ai)
                    installed = true
                } catch (e: PackageManager.NameNotFoundException) { }
            }
            if (!installed) {
                val plus = label(34f, alpha = 0.7f).apply {
                    text = "+"
                    gravity = Gravity.CENTER
                }
                cell.addView(plus, LinearLayout.LayoutParams(dp(56), dp(56)))
                name.text = "Добавить"
            }
            cell.addView(name, LinearLayout.LayoutParams(dp(96), WRAP))
            val canLaunch = installed
            cell.setOnClickListener { if (canLaunch && pkg != null) launch(pkg) else pickApp(i) }
            cell.setOnLongClickListener { pickApp(i); true }
            dock.addView(cell, LinearLayout.LayoutParams(0, WRAP, 1f))
        }
        val gear = label(34f, alpha = 0.85f).apply {
            text = "⚙"
            gravity = Gravity.CENTER
            setPadding(dp(18), 0, dp(10), 0)
            setOnClickListener { openSettings() }
        }
        dock.addView(gear, LinearLayout.LayoutParams(WRAP, WRAP))
    }

    private fun launch(pkg: String) {
        val i = packageManager.getLaunchIntentForPackage(pkg)
        if (i == null) { toast("Не удалось открыть приложение"); return }
        try { startActivity(i) } catch (e: Exception) { toast("Не удалось открыть: ${e.message}") }
    }

    private fun pickApp(slot: Int) {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = packageManager.queryIntentActivities(intent, 0)
            .map { it.loadLabel(packageManager).toString() to it.activityInfo.packageName }
            .filter { it.second != packageName }
            .distinctBy { it.second }
            .sortedBy { it.first.lowercase() }
        val names = (listOf("— Очистить ячейку —") + apps.map { it.first }).toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Приложение для ячейки ${slot + 1}")
            .setItems(names) { _, which ->
                if (which == 0) prefs.edit().remove("slot$slot").apply()
                else prefs.edit().putString("slot$slot", apps[which - 1].second).apply()
                refreshDock()
            }
            .show()
    }

    // ---------- настройки ----------

    private fun openSettings() {
        val items = arrayOf(
            "Видео для фона: выбрать файл",
            "Видео для фона: из галереи",
            "Убрать видео",
            "Город для погоды",
            "Доступ к названиям треков",
            "Проверить данные машины",
            "Расход топлива (для запаса хода)",
            "Отступ снизу под панель Flyme",
        )
        AlertDialog.Builder(this)
            .setTitle("Настройки")
            .setItems(items) { _, w ->
                when (w) {
                    0 -> pickVideoDocument()
                    1 -> pickFromGallery()
                    2 -> {
                        File(filesDir, BG_FILE).delete()
                        video.setVideo(null)
                    }
                    3 -> askCity()
                    4 -> openNotificationAccess()
                    5 -> {
                        car.connect()
                        updateCar()
                        toast(if (car.available) "Сервис машины найден" else "Сервис машины на этой прошивке недоступен")
                    }
                    6 -> askConsumption()
                    7 -> askBottomGap()
                }
            }
            .show()
    }

    // ---------- видео ----------

    private fun loadVideo() {
        val f = File(filesDir, BG_FILE)
        video.setVideo(if (f.exists()) Uri.fromFile(f) else null)
    }

    private fun pickVideoDocument() {
        val open = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("video/*")
        try {
            startActivityForResult(open, REQ_VIDEO)
        } catch (e: ActivityNotFoundException) {
            try {
                val get = Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("video/*")
                startActivityForResult(get, REQ_VIDEO)
            } catch (e2: ActivityNotFoundException) {
                toast("Проводника нет, открываю список видео")
                pickFromGallery()
            }
        }
    }

    @Deprecated("Activity API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_VIDEO && resultCode == RESULT_OK) data?.data?.let { importVideo(it) }
    }

    private fun pickFromGallery() {
        val perm = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_VIDEO
        else Manifest.permission.READ_EXTERNAL_STORAGE
        if (checkSelfPermission(perm) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(perm), REQ_STORAGE)
            return
        }
        val base = if (Build.VERSION.SDK_INT >= 29) MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        else MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val found = ArrayList<Pair<String, Uri>>()
        try {
            contentResolver.query(
                base,
                arrayOf(MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME),
                null, null,
                MediaStore.Video.Media.DATE_ADDED + " DESC",
            )?.use { c ->
                while (c.moveToNext()) {
                    found.add((c.getString(1) ?: "видео") to ContentUris.withAppendedId(base, c.getLong(0)))
                }
            }
        } catch (e: Exception) { }
        if (found.isEmpty()) {
            toast("Видео не найдено. Скачайте mp4 на машину, например в папку Download")
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Выберите видео")
            .setItems(found.map { it.first }.toTypedArray()) { _, w -> importVideo(found[w].second) }
            .show()
    }

    /** Копируем видео к себе, чтобы фон не пропадал после перезагрузки. */
    private fun importVideo(src: Uri) {
        toast("Копирую видео…")
        io.execute {
            val tmp = File(filesDir, "$BG_FILE.tmp")
            val ok = try {
                val input = contentResolver.openInputStream(src) ?: throw IllegalStateException("нет доступа")
                input.use { inp -> tmp.outputStream().use { out -> inp.copyTo(out) } }
                tmp.renameTo(File(filesDir, BG_FILE))
            } catch (e: Exception) {
                false
            }
            runOnUiThread {
                if (ok) { loadVideo(); toast("Фон установлен") } else toast("Не удалось скопировать видео")
            }
        }
    }

    // ---------- погода ----------

    private fun askCity() {
        val input = EditText(this).apply {
            setText(prefs.getString("city", "Тбилиси"))
            setSingleLine()
        }
        AlertDialog.Builder(this)
            .setTitle("Город для погоды")
            .setView(input)
            .setPositiveButton("OK") { _, _ ->
                val q = input.text.toString().trim()
                if (q.isNotEmpty()) io.execute {
                    val r = try { Weather.geocode(q) } catch (e: Exception) { null }
                    runOnUiThread {
                        if (r == null) {
                            toast("Город не найден или нет интернета")
                        } else {
                            prefs.edit()
                                .putString("city", r.first)
                                .putFloat("lat", r.second.toFloat())
                                .putFloat("lon", r.third.toFloat())
                                .apply()
                            updateWeather()
                        }
                    }
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun updateWeather() {
        lastWeather = System.currentTimeMillis()
        val lat = prefs.getFloat("lat", 41.7151f).toDouble()
        val lon = prefs.getFloat("lon", 44.8271f).toDouble()
        val city = prefs.getString("city", "Тбилиси")
        io.execute {
            val r = try { Weather.fetch(lat, lon) } catch (e: Exception) { null }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                if (r == null) {
                    weatherDesc.text = "Нет связи с погодой"
                    lastWeather = System.currentTimeMillis() - WEATHER_EVERY + 2 * 60_000L
                    return@runOnUiThread
                }
                val (icon, desc) = Weather.describe(r.code)
                weatherIcon.text = icon
                weatherNow = r.temp
                weatherTemp.text = "${r.temp.roundToInt()}°"
                weatherDesc.text = desc
                weatherExtra.text = "$city · ${r.min.roundToInt()}…${r.max.roundToInt()}° · ветер ${(r.wind / 3.6).roundToInt()} м/с"
            }
        }
    }

    // ---------- машина ----------

    private fun askCarPermission() {
        val need = CAR_PERMS.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (need.isNotEmpty()) requestPermissions(need.toTypedArray(), REQ_CAR)
    }

    private fun updateCar() {
        if (!car.available) car.connect()
        val range = car.float(CarData.RANGE_REMAINING)?.takeIf { it > 0f }
        val fuel = car.float(CarData.FUEL_LEVEL)?.takeIf { it >= 0f }
        val cap = car.float(CarData.FUEL_CAPACITY)?.takeIf { it > 0f }
        val odo = car.float(CarData.ODOMETER)?.takeIf { it > 0f }
        val out = car.float(CarData.OUTSIDE_TEMP)

        // Литры в баке: стандарт — миллилитры, но некоторые прошивки отдают литры.
        val liters = fuel?.let { if (it > 200f) it / 1000f else it }
        val capLiters = cap?.let { if (it > 200f) it / 1000f else it } ?: DEFAULT_TANK
        val percent = liters?.let { (it / capLiters * 100f).coerceIn(0f, 100f) }

        carFuel.text = percent?.let { "${it.roundToInt()}%" } ?: "—"

        // Запас хода: стандарт — метры. Geely часто отдаёт километры,
        // поэтому маленькие значения считаем километрами. Если машина молчит —
        // считаем сами по топливу и расходу.
        val consumption = prefs.getFloat("consumption", DEFAULT_CONSUMPTION)
        val rangeKm = range?.let { if (it < 3000f) it else it / 1000f }
        carRange.text = when {
            rangeKm != null -> "${rangeKm.roundToInt()} км"
            liters != null && consumption > 0f -> "≈${(liters / consumption * 100f).roundToInt()} км"
            else -> "—"
        }

        // Пробег почти всегда закрыт для сторонних приложений, поэтому
        // вместо пустого «—» показываем литры в баке.
        val odoCaption = carOdo.tag as TextView
        if (odo != null) {
            val km = if (odo > 3_000_000f) odo / 1000f else odo
            carOdo.text = "${km.roundToInt()} км"
            odoCaption.text = "Пробег"
        } else {
            carOdo.text = liters?.let { "${it.roundToInt()} л" } ?: "—"
            odoCaption.text = "В баке"
        }

        // За бортом: если датчик молчит или явно врёт (сильно расходится
        // с погодой), берём температуру из прогноза.
        val outCaption = carOutside.tag as TextView
        val w = weatherNow
        val carOk = out != null && out > -60f && out < 70f &&
            (w == null || kotlin.math.abs(out - w) <= OUTSIDE_TOLERANCE)
        when {
            carOk -> {
                carOutside.text = "${out!!.roundToInt()}°"
                outCaption.text = "За бортом"
            }
            w != null -> {
                carOutside.text = "${w.roundToInt()}°"
                outCaption.text = "За бортом (прогноз)"
            }
            else -> {
                carOutside.text = "—"
                outCaption.text = "За бортом"
            }
        }

        carHint.visibility =
            if (range == null && fuel == null && odo == null && out == null) View.VISIBLE else View.GONE
    }

    private fun askConsumption() {
        val input = EditText(this).apply {
            setText(prefs.getFloat("consumption", DEFAULT_CONSUMPTION).toString())
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
            setSingleLine()
        }
        AlertDialog.Builder(this)
            .setTitle("Средний расход, л/100 км")
            .setView(input)
            .setPositiveButton("OK") { _, _ ->
                val v = input.text.toString().replace(',', '.').toFloatOrNull()
                if (v != null && v in 2f..40f) {
                    prefs.edit().putFloat("consumption", v).apply()
                    updateCar()
                } else toast("Введите число от 2 до 40")
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun askBottomGap() {
        val values = intArrayOf(-1, 0, 60, 80, 100, 120, 140, 160)
        val names = values.map { if (it < 0) "Авто" else "$it dp" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Отступ снизу")
            .setItems(names) { _, w ->
                prefs.edit().putInt("bottom_gap", values[w]).apply()
                applyPadding()
            }
            .show()
    }

    /** Отступы содержимого: базовые + системные панели. */
    private fun applyPadding() {
        if (!::content.isInitialized) return
        val manual = prefs.getInt("bottom_gap", -1)
        val bottom = when {
            manual >= 0 -> dp(manual)
            // Flyme часто не сообщает высоту своей нижней панели — тогда берём запас.
            insetBottom == 0 -> dp(AUTO_BOTTOM_GAP)
            else -> insetBottom
        }
        content.setPadding(
            dp(32) + insetLeft,
            dp(24) + insetTop,
            dp(32) + insetRight,
            dp(16) + bottom,
        )
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        when (requestCode) {
            REQ_CAR -> {
                car.connect()
                updateCar()
            }
            REQ_STORAGE ->
                if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) pickFromGallery()
                else toast("Без доступа к файлам список видео не открыть. Попробуйте «выбрать файл»")
        }
    }

    // ---------- музыка ----------

    private fun showMusic(title: String?, artist: String?, playing: Boolean) {
        musicTitle.text = title ?: "Ничего не играет"
        musicArtist.text = artist ?: ""
        playButton.text = if (playing) "⏸" else "▶"
        musicHint.visibility = if (music.hasAccess) View.GONE else View.VISIBLE
    }

    private fun openNotificationAccess() {
        try {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        } catch (e: Exception) {
            toast("На этой прошивке экран доступа скрыт. Кнопки музыки всё равно работают")
        }
    }

    // ---------- мелочи ----------

    private fun dp(v: Int) = (v * resources.displayMetrics.density).roundToInt()

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    companion object {
        private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
        private const val SLOTS = 6
        private const val BG_FILE = "background.mp4"
        private const val REQ_VIDEO = 1
        private const val REQ_STORAGE = 2
        private const val REQ_CAR = 3
        private const val WEATHER_EVERY = 20 * 60_000L
        private const val DEFAULT_CONSUMPTION = 10f   // л/100 км, Atlas 2.0T в городе
        private const val DEFAULT_TANK = 60f          // л, если машина не сообщает объём бака
        private const val OUTSIDE_TOLERANCE = 12.0    // °C расхождения с прогнозом
        private const val AUTO_BOTTOM_GAP = 96        // dp под нижнюю панель Flyme
        private val CAR_PERMS = listOf(
            "android.car.permission.CAR_ENERGY",
            "android.car.permission.CAR_INFO",
            "android.car.permission.CAR_EXTERIOR_ENVIRONMENT",
        )
    }
}
