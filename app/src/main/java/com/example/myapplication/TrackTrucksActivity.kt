package com.example.myapplication

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.example.myapplication.fragments.MapboxFragment
import com.example.myapplication.models.LocationsResponse
import com.example.myapplication.models.TruckLocation
import com.example.myapplication.network.RetrofitClient
import com.example.myapplication.utils.SessionManager
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.button.MaterialButton
import com.google.android.material.progressindicator.LinearProgressIndicator
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response

class TrackTrucksActivity : AppCompatActivity() {
    private lateinit var sessionManager: SessionManager
    private lateinit var truckListContainer: LinearLayout
    private lateinit var truckSelectionContainer: LinearLayout
    private lateinit var routeProgress: LinearProgressIndicator
    private var mapFragment: MapboxFragment? = null
    private val handler = Handler(Looper.getMainLooper())
    private val updateInterval = 5000L // 5 seconds

    private val updateRunnable = object : Runnable {
        override fun run() {
            fetchTruckLocations()
            handler.postDelayed(this, updateInterval)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sessionManager = SessionManager(this)
        enableEdgeToEdge()
        setContentView(R.layout.activity_track_trucks)

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.track_trucks_root)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        truckListContainer = findViewById(R.id.truck_list_container)
        truckSelectionContainer = findViewById(R.id.truck_selection_container)
        routeProgress = findViewById(R.id.legend_route_progress)

        findViewById<ImageButton>(R.id.btn_back).setOnClickListener {
            finish()
        }

        mapFragment = supportFragmentManager.findFragmentById(R.id.map_fragment_container) as? MapboxFragment
        if (mapFragment == null) {
            mapFragment = MapboxFragment.newInstance(MapboxFragment.MODE_FULL)
            supportFragmentManager.beginTransaction()
                .replace(R.id.map_fragment_container, mapFragment!!)
                .commit()
        }

        setupBottomNavigation()
    }

    override fun onResume() {
        super.onResume()
        handler.post(updateRunnable)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(updateRunnable)
    }

    private fun fetchTruckLocations() {
        RetrofitClient.instance.getLocations().enqueue(object : Callback<LocationsResponse> {
            override fun onResponse(call: Call<LocationsResponse>, response: Response<LocationsResponse>) {
                if (response.isSuccessful && response.body()?.success == true) {
                    val trucks = response.body()?.data ?: emptyList()
                    updateTruckList(trucks)
                    mapFragment?.updateTrucks(trucks, autoCenterOnFirst = false)
                }
            }

            override fun onFailure(call: Call<LocationsResponse>, t: Throwable) {
                // Log error
            }
        })
    }

    private fun updateTruckList(trucks: List<TruckLocation>) {
        truckListContainer.removeAllViews()
        truckSelectionContainer.removeAllViews()
        val inflater = LayoutInflater.from(this)

        trucks.forEach { truck ->
            // 1. Populate Selection Cards
            val selectionCard = inflater.inflate(R.layout.item_truck_selection_card, truckSelectionContainer, false)
            selectionCard.findViewById<TextView>(R.id.tv_truck_id).text = truck.truckId
            selectionCard.findViewById<TextView>(R.id.tv_location).text = "Purok 2" // Simplified

            // Highlight first truck as selected (as in screenshot)
            if (truck == trucks.firstOrNull()) {
                selectionCard.findViewById<LinearLayout>(R.id.selection_background).setBackgroundResource(R.drawable.bg_selected_truck)
                selectionCard.findViewById<TextView>(R.id.tv_truck_id).setTextColor(Color.WHITE)
                selectionCard.findViewById<TextView>(R.id.tv_location).setTextColor(Color.parseColor("#E0FFFFFF"))
                selectionCard.findViewById<com.google.android.material.card.MaterialCardView>(R.id.selection_card).strokeWidth = 0
            }

            selectionCard.setOnClickListener {
                mapFragment?.updateTrucks(listOf(truck), autoCenterOnFirst = true)
            }
            truckSelectionContainer.addView(selectionCard)

            // 2. Populate Detailed Cards (All Trucks)
            val card = inflater.inflate(R.layout.item_truck_card, truckListContainer, false)
            
            card.findViewById<TextView>(R.id.tv_truck_id).text = truck.truckId
            card.findViewById<TextView>(R.id.tv_plate_number).text = truck.plateNumber ?: "N/A"
            card.findViewById<TextView>(R.id.tv_driver_name).text = "Driver: ${truck.driverName ?: "Unknown"}"
            card.findViewById<TextView>(R.id.tv_speed).text = "${truck.speed.toInt()} km/h"
            card.findViewById<TextView>(R.id.tv_last_update).text = truck.updatedAt ?: "N/A"
            
            val statusBadge = card.findViewById<TextView>(R.id.tv_status_badge)
            statusBadge.text = truck.status.lowercase()
            
            when (truck.status.lowercase()) {
                "active" -> {
                    statusBadge.setTextColor(Color.parseColor("#2E7D32"))
                    statusBadge.background.setTint(Color.parseColor("#E8F5E9"))
                }
                "idle" -> {
                    statusBadge.setTextColor(Color.parseColor("#A18805"))
                    statusBadge.background.setTint(Color.parseColor("#FFF9C4"))
                }
                else -> { // offline
                    statusBadge.setTextColor(Color.parseColor("#9E9E9E"))
                    statusBadge.background.setTint(Color.parseColor("#F5F5F5"))
                }
            }

            // Estimate Purok based on coordinates (simplified for demo)
            card.findViewById<TextView>(R.id.tv_location).text = "Purok 2"

            card.setOnClickListener {
                showTruckDetailsDialog(truck)
            }

            truckListContainer.addView(card)
        }
    }

    private fun showTruckDetailsDialog(truck: TruckLocation) {
        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_truck_details, null)
        val dialog = com.google.android.material.bottomsheet.BottomSheetDialog(this, R.style.TransparentBottomSheetDialogTheme)
        dialog.setContentView(dialogView)

        dialogView.findViewById<TextView>(R.id.dialog_truck_id).text = truck.truckId
        dialogView.findViewById<TextView>(R.id.dialog_plate_number).text = truck.plateNumber ?: "N/A"
        dialogView.findViewById<TextView>(R.id.dialog_location).text = "Purok 2"
        dialogView.findViewById<TextView>(R.id.dialog_speed).text = "${truck.speed.toInt()} km/h"
        dialogView.findViewById<TextView>(R.id.dialog_driver).text = truck.driverName ?: "Unknown"
        dialogView.findViewById<TextView>(R.id.dialog_updated).text = truck.updatedAt ?: "N/A"
        dialogView.findViewById<TextView>(R.id.dialog_status).text = truck.status.uppercase()
        
        val statusTv = dialogView.findViewById<TextView>(R.id.dialog_status)
        when (truck.status.lowercase()) {
            "active" -> statusTv.setTextColor(Color.parseColor("#4CAF50"))
            "idle" -> statusTv.setTextColor(Color.parseColor("#A18805"))
            else -> statusTv.setTextColor(Color.parseColor("#9E9E9E"))
        }

        dialogView.findViewById<View>(R.id.btn_close).setOnClickListener {
            dialog.dismiss()
        }

        dialogView.findViewById<View>(R.id.btn_track_on_map).setOnClickListener {
            mapFragment?.updateTrucks(listOf(truck), autoCenterOnFirst = true)
            dialog.dismiss()
            // Collapse bottom sheet if needed
            val bottomSheet = findViewById<View>(R.id.bottom_panel)
            val behavior = com.google.android.material.bottomsheet.BottomSheetBehavior.from(bottomSheet)
            behavior.state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_COLLAPSED
        }

        dialog.show()
    }

    private fun setupBottomNavigation() {
        val bottomNav = findViewById<BottomNavigationView>(R.id.bottom_navigation)
        val userRole = sessionManager.getUser()?.role ?: "resident"

        bottomNav.menu.clear()
        if (userRole == "admin") {
            bottomNav.inflateMenu(R.menu.admin_bottom_nav_menu)
        } else {
            bottomNav.inflateMenu(R.menu.resident_bottom_nav_menu)
        }

        bottomNav.selectedItemId = R.id.nav_track

        bottomNav.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_track -> true
                R.id.nav_complaints -> {
                    val intent = if (userRole == "admin") Intent(this, ComplaintsActivity::class.java) 
                                 else Intent(this, ResidentComplaintsActivity::class.java)
                    startActivity(intent)
                    overridePendingTransition(0, 0)
                    finish()
                    true
                }
                R.id.nav_settings -> {
                    val intent = if (userRole == "admin") Intent(this, AdminSettingsActivity::class.java) 
                                 else Intent(this, ResidentSettingsActivity::class.java)
                    startActivity(intent)
                    overridePendingTransition(0, 0)
                    finish()
                    true
                }
                R.id.nav_home, R.id.nav_monitor -> {
                    val intent = if (userRole == "admin") Intent(this, AdminDashboardActivity::class.java) 
                                 else Intent(this, ResidentDashboardActivity::class.java)
                    startActivity(intent)
                    overridePendingTransition(0, 0)
                    finish()
                    true
                }
                R.id.nav_reports -> {
                    startActivity(Intent(this, AnalyticsActivity::class.java))
                    overridePendingTransition(0, 0)
                    finish()
                    true
                }
                R.id.nav_users -> {
                    startActivity(Intent(this, UserManagementActivity::class.java))
                    overridePendingTransition(0, 0)
                    finish()
                    true
                }
                else -> false
            }
        }
    }
}
