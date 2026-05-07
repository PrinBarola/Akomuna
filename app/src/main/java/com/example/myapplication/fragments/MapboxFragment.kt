package com.example.myapplication.fragments

import android.location.Location
import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import com.example.myapplication.R
import com.example.myapplication.utils.CustomNotification
import com.mapbox.geojson.Point
import com.mapbox.maps.CameraBoundsOptions
import com.mapbox.maps.CameraOptions
import com.mapbox.maps.CoordinateBounds
import com.mapbox.maps.MapView
import com.mapbox.maps.Style
import com.mapbox.maps.extension.style.layers.properties.generated.LineJoin
import com.mapbox.maps.plugin.annotation.annotations
import com.mapbox.maps.plugin.annotation.generated.*

class MapboxFragment : Fragment() {

    companion object {
        const val MODE_DASHBOARD = "dashboard"
        const val MODE_FULL = "full"
        private const val ARG_MODE = "map_mode"

        fun newInstance(mode: String): MapboxFragment {
            val fragment = MapboxFragment()
            val args = Bundle()
            args.putString(ARG_MODE, mode)
            fragment.arguments = args
            return fragment
        }
    }

    private var mapView: MapView? = null
    private var pointAnnotationManager: PointAnnotationManager? = null
    private var polylineAnnotationManager: PolylineAnnotationManager? = null
    private var truckRoutePoints = mutableMapOf<String, MutableList<Point>>()
    private var mapMode: String = MODE_DASHBOARD
    
    // Geofencing Zones - LOGIC ONLY (Invisible on Map)
    data class PurokZone(val name: String, val latitude: Double, val longitude: Double, val radiusMeters: Double)
    private val purokZones = listOf(
        PurokZone("Purok 2", 13.9402, 121.1638, 220.0),
        PurokZone("Purok 3", 13.9375, 121.1660, 230.0),
        PurokZone("Purok 4", 13.9430, 121.1625, 250.0),
        PurokZone("Dos Riles", 13.9358, 121.1595, 200.0),
        PurokZone("Sentro", 13.9388, 121.1645, 180.0),
        PurokZone("San Isidro", 13.9342, 121.1620, 210.0),
        PurokZone("Paraiso", 13.9325, 121.1602, 200.0),
        PurokZone("Riverside", 13.9365, 121.1678, 240.0),
        PurokZone("Kalaw Street", 13.9395, 121.1580, 150.0),
        PurokZone("Home Subdivision", 13.9415, 121.1565, 260.0),
        PurokZone("Tanco Road / Ayala Highway", 13.9312, 121.1705, 300.0),
        PurokZone("Brixton Area", 13.9382, 121.1552, 230.0)
    )
    
    private val notifiedZones = mutableSetOf<String>()
    private val etaNotifiedZones = mutableSetOf<String>()
    private var lastInsidePurok: String? = null
    private var hasCollectedFromAtLeastOneZone = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        mapMode = arguments?.getString(ARG_MODE) ?: MODE_DASHBOARD
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? {
        val view = inflater.inflate(R.layout.fragment_mapbox, container, false)
        mapView = view.findViewById(R.id.mapView)
        return view
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setupMap()
    }

    private fun setupMap() {
        val mapboxMap = mapView?.mapboxMap ?: return
        
        // 🎨 OUTDOORS STYLE — Detailed terrain and colored roads (Angkas style)
        mapboxMap.loadStyle(Style.OUTDOORS) {
            setupAnnotationManagers()
        }

        // Default: Barangay Balintawak, Lipa City (13.9388, 121.1645)
        val initialCenter = Point.fromLngLat(121.1645, 13.9388)
        
        // NO RESTRICTIONS — Full Freedom to Zoom and Pan like Angkas
        mapboxMap.setCamera(CameraOptions.Builder()
            .center(initialCenter)
            .zoom(15.0)
            .build())
    }

    private fun setupAnnotationManagers() {
        mapView?.let {
            pointAnnotationManager = it.annotations.createPointAnnotationManager()
            polylineAnnotationManager = it.annotations.createPolylineAnnotationManager()
        }
    }

    /**
     * Updates trucks location live.
     */
    fun updateTrucks(trucks: List<com.example.myapplication.models.TruckLocation>, autoCenterOnFirst: Boolean = false) {
        pointAnnotationManager?.deleteAll()
        polylineAnnotationManager?.deleteAll()

        trucks.forEachIndexed { index, truck ->
            val currentPoint = Point.fromLngLat(truck.longitude, truck.latitude)
            
            // 🚛 TRUCK MARKER - Light Blue (#2196F3)
            val pointAnnotationOptions = PointAnnotationOptions()
                .withPoint(currentPoint)
                .withIconColor("#2196F3")
            pointAnnotationManager?.create(pointAnnotationOptions)

            if (autoCenterOnFirst && index == 0) {
                mapView?.mapboxMap?.setCamera(CameraOptions.Builder()
                    .center(currentPoint)
                    .build())
            }

            // 🛣️ ROUTE LINE — STRAVA-STYLE (Light Blue, 8px)
            val points = truckRoutePoints.getOrPut(truck.truckId) { mutableListOf() }
            if (points.isEmpty() || points.last() != currentPoint) {
                points.add(currentPoint)
            }
            
            drawRouteLine(points)

            // ⏰📢 NOTIFICATION LOGIC (Invisible Zones) - Only for the active driver if needed, 
            // but usually processed locally for the resident.
            checkGeofenceAndETA(truck.latitude, truck.longitude, truck.speed, truck.isFull)
        }
    }

    private fun drawRouteLine(points: List<Point>) {
        if (points.size < 2) return
        
        val polylineAnnotationOptions = PolylineAnnotationOptions()
            .withPoints(points)
            .withLineColor("#2196F3") // Light Blue
            .withLineWidth(8.0)
            .withLineJoin(LineJoin.ROUND)
            .withLineOpacity(0.8) // Slight transparency for modern look
        
        polylineAnnotationManager?.create(polylineAnnotationOptions)
    }

    private fun checkGeofenceAndETA(lat: Double, lng: Double, speed: Double, isTruckFull: Boolean) {
        // C. TRUCK FULL LOGIC
        if (hasCollectedFromAtLeastOneZone && isTruckFull) {
            return
        }

        val currentLoc = Location("").apply {
            latitude = lat
            longitude = lng
        }

        var currentlyInside: String? = null
        
        for (zone in purokZones) {
            val zoneLoc = Location("").apply {
                latitude = zone.latitude
                longitude = zone.longitude
            }
            val distance = currentLoc.distanceTo(zoneLoc)

            // B. ARRIVAL ALERT
            if (distance <= zone.radiusMeters) {
                currentlyInside = zone.name
                if (zone.name != lastInsidePurok && !notifiedZones.contains(zone.name)) {
                    val message = "🚛 Garbage Truck Update: The truck is now entering ${zone.name}. Please prepare your trash!"
                    activity?.let { CustomNotification.showTopNotification(it, message, false) }
                    // Trigger SMS alert logic here if integrated
                    notifiedZones.add(zone.name)
                    hasCollectedFromAtLeastOneZone = true
                }
            } else {
                if (lastInsidePurok == zone.name) {
                    // Reset if left
                }

                // A. 15-MINUTE EARLY ALERT
                if (speed > 1.0) { 
                    val etaSeconds = distance / speed
                    if (etaSeconds <= 900 && !etaNotifiedZones.contains(zone.name)) {
                        val message = "⏳ Garbage Truck Update: The truck is estimated to arrive in ${zone.name} in about 15 minutes. Please bring out your trash now!"
                        activity?.let { CustomNotification.showTopNotification(it, message, false) }
                        etaNotifiedZones.add(zone.name)
                    }
                }
            }
        }
        lastInsidePurok = currentlyInside
    }

    fun clearMap() {
        pointAnnotationManager?.deleteAll()
        polylineAnnotationManager?.deleteAll()
        truckRoutePoints.clear()
        notifiedZones.clear()
        etaNotifiedZones.clear()
        lastInsidePurok = null
        hasCollectedFromAtLeastOneZone = false
    }
}
