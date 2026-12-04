package bd.atlastrail.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.os.CancellationSignal
import androidx.core.widget.doAfterTextChanged
import androidx.work.WorkManager
import bd.atlastrail.data.*
import bd.atlastrail.domain.*
import bd.atlastrail.work.VisitSchedule
import com.bumptech.glide.Glide
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.button.MaterialButton
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {
    private val teal = Color.rgb(23, 107, 100)
    private val ink = Color.rgb(22, 47, 46)
    private val muted = Color.rgb(83, 104, 102)
    private val paper = Color.rgb(245, 247, 245)
    private val io = Executors.newSingleThreadExecutor()
    private val store by lazy { TrailStore.open(this) }
    private lateinit var body: FrameLayout
    private lateinit var status: TextView
    private lateinit var navigation: BottomNavigationView
    private var map: MapView? = null
    private var markerLayer = listOf<Marker>()
    private var tab = 1
    private var rows = listOf<Landmark>()
    private var history = listOf<Visit>()
    private var historyLoaded = false
    private var deleted = listOf<Pair<Long,String>>()
    private var minimum = ""
    private var descending = true
    private var results: LinearLayout? = null
    private var visitList: LinearLayout? = null
    private var removedList: LinearLayout? = null
    private var draftTitle = ""
    private var draftLat = ""
    private var draftLon = ""
    private var imageUri: Uri? = null
    private var imageLabel: TextView? = null
    private var imagePreview: ImageView? = null
    private var latField: EditText? = null
    private var lonField: EditText? = null
    private var pendingLocation: ((Location) -> Unit)? = null
    private var signal: CancellationSignal? = null
    private var busy = false
    private var lastMessage = "Loading saved landmarks…"
    private val handler = Handler(Looper.getMainLooper())
    private val permission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val callback = pendingLocation
        pendingLocation = null
        if (callback != null) {
            if (canLocate()) locate(callback) else message("Location permission denied. Enable it to record a visit.")
        }
    }
    private val imagePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            imageUri = uri
            runCatching { contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            renderImage()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Configuration.getInstance().load(this, getSharedPreferences("map_preferences", MODE_PRIVATE))
        Configuration.getInstance().userAgentValue = "AtlasTrail/1.0 (${packageName})"
        Configuration.getInstance().osmdroidBasePath = filesDir.resolve("map")
        Configuration.getInstance().osmdroidTileCache = filesDir.resolve("map/tiles")
        savedInstanceState?.let {
            tab = it.getInt("tab",1); minimum = it.getString("minimum", ""); descending = it.getBoolean("descending",true)
            draftTitle = it.getString("title", ""); draftLat = it.getString("lat", ""); draftLon = it.getString("lon", "")
            imageUri = it.getString("image")?.let(Uri::parse)
        }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(paper) }
        val top = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20),dp(16),dp(20),dp(12)); setBackgroundColor(Color.WHITE) }
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val title = text("AtlasTrail", 27, ink, true)
        header.addView(title, LinearLayout.LayoutParams(0,-2,1f))
        header.addView(button("Refresh") { refresh() })
        top.addView(header)
        status = text(lastMessage,13,muted)
        top.addView(status)
        root.addView(top)
        body = FrameLayout(this)
        root.addView(body, LinearLayout.LayoutParams(-1,0,1f))
        navigation = BottomNavigationView(this).apply {
            setBackgroundColor(Color.WHITE)
            menu.add(0,1,0,"Map").setIcon(android.R.drawable.ic_dialog_map)
            menu.add(0,2,1,"Landmarks").setIcon(android.R.drawable.ic_menu_gallery)
            menu.add(0,3,2,"Activity").setIcon(android.R.drawable.ic_menu_recent_history)
            menu.add(0,4,3,"Add/View").setIcon(android.R.drawable.ic_input_add)
            setOnItemSelectedListener { item -> tab = item.itemId; showTab(); true }
        }
        root.addView(navigation)
        setContentView(root)
        navigation.selectedItemId = tab
        showTab()
        VisitSchedule.recover(this)
        WorkManager.getInstance(this).getWorkInfosByTagLiveData(VisitSchedule.TAG).observe(this) { readCache() }
        readCache()
        refresh()
    }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("tab", tab); outState.putString("minimum", minimum); outState.putBoolean("descending", descending)
        outState.putString("title", draftTitle); outState.putString("lat", draftLat); outState.putString("lon", draftLon)
        outState.putString("image", imageUri?.toString()); super.onSaveInstanceState(outState)
    }
    override fun onResume() { super.onResume(); map?.onResume() }
    override fun onPause() { map?.onPause(); super.onPause() }
    override fun onDestroy() { signal?.cancel(); map?.onDetach(); io.shutdown(); handler.removeCallbacksAndMessages(null); super.onDestroy() }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun text(value: String, size: Int = 15, color: Int = ink, bold: Boolean = false) = TextView(this).apply {
        text = value; textSize = size.toFloat(); setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }
    private fun button(label: String, action: () -> Unit) = MaterialButton(this).apply { text = label; isAllCaps = false; setOnClickListener { action() } }
    private fun shape(color: Int, radius: Int = 16) = GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }
    private fun vertical() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun section(parent: LinearLayout, title: String, detail: String) {
        parent.addView(text(title,22,ink,true)); parent.addView(text(detail,14,muted).apply { setPadding(0,dp(4),0,dp(12)) })
    }
    private fun card(parent: LinearLayout): LinearLayout = vertical().apply {
        background = shape(Color.WHITE); setPadding(dp(14),dp(12),dp(14),dp(12))
        parent.addView(this, LinearLayout.LayoutParams(-1,-2).apply { bottomMargin = dp(10) })
    }
    private fun scrolling(): LinearLayout {
        val layout = vertical().apply { setPadding(dp(16),dp(16),dp(16),dp(24)) }
        body.addView(ScrollView(this).apply { isFillViewport = true; addView(layout) }, FrameLayout.LayoutParams(-1,-1))
        return layout
    }
    private fun message(value: String) { if (!isDestroyed) Toast.makeText(this,value,Toast.LENGTH_LONG).show() }
    private fun setStatus(value: String) { lastMessage = value; status.text = value }
    private fun onUi(action: () -> Unit) = runOnUiThread { if (!isFinishing && !isDestroyed) action() }
    private fun readCache() {
        if (io.isShutdown) return
        io.execute {
            runCatching { Triple(store.landmarks(),store.visits(),store.deleted()) }.onSuccess { data ->
                onUi {
                    if (historyLoaded) {
                        val old = history.associateBy { it.id }
                        data.second.filter { row -> old[row.id]?.let { !TrailRules.isTerminal(it.status) && TrailRules.isTerminal(row.status) } == true }.forEach { row ->
                            message(if (row.status == "done") "Visit completed: ${row.distance?.let { number(it) } ?: "?"} m" else "Visit failed: ${row.error ?: "Unknown error"}")
                        }
                    }
                    rows = data.first; history = data.second; deleted = data.third; historyLoaded = true
                    updateContent()
                }
            }.onFailure { onUi { setStatus("Local storage error") } }
        }
    }
    private fun refresh() {
        if (busy || io.isShutdown) return
        busy = true; setStatus("Refreshing landmarks…")
        io.execute {
            val result = runCatching { store.refreshLandmarks() }
            onUi {
                busy = false
                result.onSuccess { setStatus("Synced • ${DateFormat.getTimeInstance(DateFormat.SHORT).format(Date())}") }
                    .onFailure { setStatus("Saved data • ${it.message ?: "Unable to connect"}"); message("Refresh failed. Showing saved data.") }
                readCache()
            }
        }
    }
    private fun showTab() {
        map?.onPause(); map?.onDetach(); map = null; markerLayer = emptyList()
        results = null; visitList = null; removedList = null; imageLabel = null; imagePreview = null; latField = null; lonField = null
        body.removeAllViews()
        when(tab) { 1 -> showMap(); 2 -> showLandmarks(); 3 -> showActivity(); 4 -> showAdd() }
    }
    private fun updateContent() {
        when(tab) { 1 -> updateMap(); 2 -> updateList(); 3 -> updateHistory(); 4 -> updateDeleted() }
    }
    private fun showMap() {
        val wrap = vertical()
        val note = text("Bangladesh   •   Low score: red   ·   High: green",13,muted).apply { setPadding(dp(16),dp(12),dp(16),dp(10)) }
        wrap.addView(note)
        val view = MapView(this).apply {
            setTileSource(TileSourceFactory.MAPNIK); setMultiTouchControls(true)
            controller.setZoom(7.0); controller.setCenter(GeoPoint(23.685,90.3563))
        }
        map = view
        wrap.addView(view,LinearLayout.LayoutParams(-1,0,1f))
        wrap.addView(text("© OpenStreetMap contributors",11,muted).apply { gravity = Gravity.END; setPadding(dp(8),dp(4),dp(12),dp(4)) })
        body.addView(wrap,FrameLayout.LayoutParams(-1,-1)); view.onResume(); updateMap()
    }
    private fun updateMap() {
        val view = map ?: return
        view.overlays.removeAll(markerLayer.toSet())
        val min = rows.minOfOrNull { it.score } ?: 0.0
        val max = rows.maxOfOrNull { it.score } ?: 0.0
        markerLayer = rows.map { landmark ->
            Marker(view).apply {
                position = GeoPoint(landmark.lat,landmark.lon); title = landmark.title; snippet = "Score ${number(landmark.score)}"
                setAnchor(Marker.ANCHOR_CENTER,Marker.ANCHOR_BOTTOM)
                val tint = when(TrailRules.scoreBand(landmark.score,min,max)) { 0 -> Color.rgb(189,61,55); 1 -> Color.rgb(209,137,34); else -> teal }
                icon = ContextCompat.getDrawable(this@MainActivity,android.R.drawable.ic_menu_mylocation)?.mutate()?.apply { setTint(tint) }
                setOnMarkerClickListener { _, _ -> detail(landmark); true }
            }
        }
        view.overlays.addAll(markerLayer); view.invalidate()
    }
    private fun showLandmarks() {
        val parent = scrolling(); section(parent,"Explore landmarks","Browse, sort and filter the server's latest scores.")
        val controls = card(parent)
        val field = EditText(this).apply {
            hint = "Minimum score (optional)"; inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
            setSingleLine(true); setText(minimum); doAfterTextChanged { minimum = it.toString(); error = if (minimum.isNotBlank() && minimum.toDoubleOrNull()?.isFinite() != true) "Enter a number" else null; updateList() }
        }
        controls.addView(field)
        val sort = button(if(descending) "Score: high to low" else "Score: low to high") { }
        sort.setOnClickListener { descending = !descending; sort.text = if(descending) "Score: high to low" else "Score: low to high"; updateList() }
        controls.addView(sort)
        results = vertical().also { parent.addView(it) }; updateList()
    }
    private fun updateList() {
        val parent = results ?: return
        parent.removeAllViews()
        if (minimum.isNotBlank() && minimum.toDoubleOrNull()?.isFinite() != true) { parent.addView(text("Enter a valid minimum score.",14,muted)); return }
        val filtered = TrailRules.filter(rows,minimum.toDoubleOrNull(),descending)
        parent.addView(text("${filtered.size} landmarks",13,muted).apply { setPadding(0,0,0,dp(10)) })
        if(filtered.isEmpty()) parent.addView(text("No landmarks match. Refresh or change the filter.",14,muted))
        filtered.forEach { landmark ->
            val tile = card(parent)
            val horizontal = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
            val photo = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; background = shape(paper,10) }
            horizontal.addView(photo,LinearLayout.LayoutParams(dp(92),dp(84)).apply { marginEnd = dp(12) })
            Glide.with(this).load(LandmarkApi.imageUrl(landmark.image)).placeholder(android.R.drawable.ic_menu_gallery).error(android.R.drawable.ic_menu_gallery).centerCrop().into(photo)
            val summary = vertical()
            summary.addView(text(landmark.title,17,ink,true)); summary.addView(text("Score ${number(landmark.score)}",15,teal,true)); summary.addView(text("${landmark.visits} visits",13,muted))
            horizontal.addView(summary,LinearLayout.LayoutParams(0,-2,1f)); tile.addView(horizontal)
            tile.setOnClickListener { detail(landmark) }; tile.addView(button("Details / visit") { detail(landmark) })
        }
    }
    private fun number(value: Double) = String.format(Locale.US,"%.2f",value)
    private fun detail(row: Landmark) {
        val contents = vertical().apply { setPadding(dp(20),dp(12),dp(20),dp(12)) }
        val picture = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        contents.addView(picture,LinearLayout.LayoutParams(-1,dp(160)))
        Glide.with(this).load(LandmarkApi.imageUrl(row.image)).placeholder(android.R.drawable.ic_menu_gallery).error(android.R.drawable.ic_menu_gallery).into(picture)
        contents.addView(text("Score ${number(row.score)} • ${row.visits} visits",17,teal,true)); contents.addView(text("${row.lat}, ${row.lon}",13,muted))
        contents.addView(text("Average distance: ${row.averageDistance?.let { number(it) + " m" } ?: "Not available"}",14))
        AlertDialog.Builder(this).setTitle(row.title).setView(contents).setPositiveButton("Record visit") { _,_ -> locate { loc -> queueVisit(row,loc) } }
            .setNeutralButton("Delete") { _,_ -> confirmDelete(row) }.setNegativeButton("Close",null).show()
    }
    private fun queueVisit(row: Landmark, loc: Location) {
        val visit = Visit(UUID.randomUUID().toString(),row.id,row.title,loc.latitude,loc.longitude,System.currentTimeMillis())
        io.execute {
            runCatching { store.insertVisit(visit); VisitSchedule.enqueue(applicationContext,visit.id) }
                .onSuccess { onUi { message("Visit saved. It will sync when connected."); navigation.selectedItemId = 3; readCache() } }
                .onFailure { onUi { message(it.message ?: "Unable to save visit") } }
        }
    }
    private fun showActivity() {
        val parent = scrolling(); section(parent,"Your activity","Visits are saved locally, even without internet.")
        visitList = vertical().also { parent.addView(it) }; updateHistory()
    }
    private fun updateHistory() {
        val parent = visitList ?: return; parent.removeAllViews()
        if(history.isEmpty()) parent.addView(text("No visits yet. Select a landmark to get started.",14,muted))
        history.forEach { row ->
            val tile = card(parent)
            tile.addView(text(row.title,17,ink,true)); tile.addView(text(DateFormat.getDateTimeInstance().format(Date(row.time)),13,muted))
            val label = when(row.status) { "done" -> "Completed • ${row.distance?.let { number(it) + " m" } ?: "Distance unavailable"}"; "pending" -> "Processing • waiting for server"; "failed" -> "Failed • ${row.error ?: "Unknown error"}"; else -> "Queued • waiting for connection" }
            tile.addView(text(label,15,if(row.status == "failed") Color.rgb(170,48,42) else teal,true))
        }
    }
    private fun field(parent: LinearLayout, hintText: String, value: String, numeric: Boolean = false, changed: (String)->Unit): EditText {
        return EditText(this).apply {
            hint = hintText; setSingleLine(true); setText(value)
            if(numeric) inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
            doAfterTextChanged { changed(it.toString()) }; parent.addView(this)
        }
    }
    private fun showAdd() {
        val parent = scrolling(); section(parent,"Add a landmark","Pin a new place with coordinates and an optional photo.")
        val form = card(parent)
        field(form,"Landmark title",draftTitle) { draftTitle = it }
        latField = field(form,"Latitude",draftLat,true) { draftLat = it }
        lonField = field(form,"Longitude",draftLon,true) { draftLon = it }
        form.addView(button("Use current GPS") { locate { loc -> draftLat = loc.latitude.toString(); draftLon = loc.longitude.toString(); latField?.setText(draftLat); lonField?.setText(draftLon) } })
        imagePreview = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; visibility = View.GONE }
        form.addView(imagePreview,LinearLayout.LayoutParams(-1,dp(144)))
        imageLabel = text("No image selected",13,muted).also { form.addView(it) }
        form.addView(button("Choose JPEG / PNG / WebP") { imagePicker.launch(arrayOf("image/jpeg","image/png","image/webp")) })
        form.addView(button("Remove photo") { imageUri = null; renderImage() }); renderImage()
        form.addView(button("Publish landmark") { publish() })
        section(parent,"Recently deleted","Restore landmarks deleted using this device.")
        removedList = vertical().also { parent.addView(it) }; updateDeleted()
    }
    private fun renderImage() {
        val uri = imageUri
        imageLabel?.text = if(uri == null) "No image selected" else "Photo selected • maximum 2 MB"
        imagePreview?.let { view -> view.visibility = if(uri == null) View.GONE else View.VISIBLE; if(uri != null) Glide.with(this).load(uri).into(view) else Glide.with(this).clear(view) }
    }
    private fun publish() {
        if(busy) { message("An operation is already running"); return }
        val title = draftTitle.trim(); val lat = draftLat.toDoubleOrNull(); val lon = draftLon.toDoubleOrNull(); val uri = imageUri
        if(title.isBlank() || lat == null || lon == null || !TrailRules.validCoordinates(lat,lon)) { message("Enter a title and valid latitude/longitude"); return }
        busy = true; setStatus("Publishing landmark…")
        io.execute {
            val result = runCatching {
                val mime = uri?.let { contentResolver.getType(it) }
                val bytes = uri?.let {
                    contentResolver.openInputStream(it)?.use { stream ->
                        val output = java.io.ByteArrayOutputStream(); val buffer = ByteArray(8192)
                        while(true) { val count = stream.read(buffer); if(count < 0) break; output.write(buffer,0,count); require(output.size() <= 2_000_000) { "Photo must be under 2 MB" } }
                        output.toByteArray()
                    } ?: error("Cannot read selected photo")
                }
                LandmarkApi.create(title,lat,lon,bytes,mime)
            }
            onUi {
                busy = false
                result.onSuccess { draftTitle = ""; draftLat = ""; draftLon = ""; imageUri = null; message("Landmark created (#$it)"); if(tab == 4) showTab(); refresh() }
                    .onFailure { setStatus("Publish failed"); message(it.message ?: "Unable to publish") }
            }
        }
    }
    private fun confirmDelete(row: Landmark) {
        AlertDialog.Builder(this).setTitle("Remove ${row.title}?").setMessage("The landmark will be hidden on the server. You can restore it later.")
            .setPositiveButton("Delete") { _,_ -> changeDeletion(row.id,true,row) }.setNegativeButton("Cancel",null).show()
    }
    private fun updateDeleted() {
        val parent = removedList ?: return; parent.removeAllViews()
        if(deleted.isEmpty()) parent.addView(text("No locally recorded deletions.",14,muted))
        deleted.forEach { (id,title) -> val tile = card(parent); tile.addView(text(title,17,ink,true)); tile.addView(button("Restore") { changeDeletion(id,false,null) }) }
    }
    private fun changeDeletion(id: Long, remove: Boolean, row: Landmark?) {
        if(busy) { message("An operation is already running"); return }
        busy = true; setStatus(if(remove) "Deleting landmark…" else "Restoring landmark…")
        io.execute {
            val result = runCatching { store.changeDeletion(id,remove,row) }
            onUi {
                busy = false
                result.onSuccess { message(if(remove) "Landmark deleted" else "Landmark restored"); readCache(); refresh() }
                    .onFailure { setStatus("Operation failed"); message(it.message ?: "Unable to update landmark") }
            }
        }
    }
    private fun canLocate() = ContextCompat.checkSelfPermission(this,Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED || ContextCompat.checkSelfPermission(this,Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    @SuppressLint("MissingPermission")
    private fun locate(callback: (Location)->Unit) {
        if(!canLocate()) { pendingLocation = callback; permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION)); return }
        val manager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val fine = ContextCompat.checkSelfPermission(this,Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val provider = listOfNotNull(LocationManager.GPS_PROVIDER.takeIf { fine },LocationManager.NETWORK_PROVIDER).firstOrNull { runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) }
        if(provider == null) { message("Enable location services and try again."); return }
        signal?.cancel()
        val request = CancellationSignal(); signal = request
        var finished = false
        val timeout = Runnable { if(!finished && !request.isCanceled) { finished = true; request.cancel(); message("Location timed out. Try again outdoors.") } }
        handler.postDelayed(timeout,25_000)
        message("Getting current location…")
        try {
            LocationManagerCompat.getCurrentLocation(manager,provider,request,ContextCompat.getMainExecutor(this)) { location ->
                if(!finished && !request.isCanceled && !isDestroyed) {
                    finished = true; handler.removeCallbacks(timeout)
                    if(location == null || !TrailRules.validCoordinates(location.latitude,location.longitude)) message("Could not obtain current location") else callback(location)
                }
            }
        } catch(e: Exception) { finished = true; handler.removeCallbacks(timeout); message(e.message ?: "Location unavailable") }
    }
}
