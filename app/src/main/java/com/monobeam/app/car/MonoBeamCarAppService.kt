package com.monobeam.app.car

import android.content.Intent
import androidx.car.app.CarAppService
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.model.Action
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.car.app.validation.HostValidator
import com.monobeam.app.MonoBeamApp
import com.monobeam.app.data.SearchResult

class MonoBeamCarAppService : CarAppService() {
    override fun createHostValidator(): HostValidator = HostValidator.ALLOW_ALL_HOSTS_VALIDATOR
    override fun onCreateSession(): Session = object : Session() {
        override fun onCreateScreen(intent: Intent): Screen = MonoBeamCarHomeScreen(carContext)
    }
}

private class MonoBeamCarHomeScreen(carContext: CarContext) : Screen(carContext) {
    override fun onGetTemplate(): Template {
        val app = carContext.applicationContext as MonoBeamApp
        val saved = app.store.savedPlaces.value
        val nav = app.navController.state.value

        val listBuilder = ItemList.Builder()
            .setNoItemsMessage("No saved places yet. Save a spot on your phone to start it from your dashboard.")

        if (nav.navigating) {
            val step = nav.route?.steps?.getOrNull(nav.currentStepIndex + 1)
                ?: nav.route?.steps?.getOrNull(nav.currentStepIndex)
            listBuilder.addItem(
                Row.Builder()
                    .setTitle(step?.instruction ?: "Guiding you on your route")
                    .addText("Remaining: ${com.monobeam.app.nav.NavigationController.formatDistance(nav.remainingDistanceMeters)}")
                    .setOnClickListener {
                        app.navController.stopNavigation()
                        invalidate()
                    }
                    .build()
            )
        }

        saved.take(5).forEach { place ->
            listBuilder.addItem(
                Row.Builder()
                    .setTitle(place.name)
                    .addText(place.subtitle.ifBlank { "Saved place" })
                    .setOnClickListener {
                        app.navController.selectDestination(SearchResult(place.name, place.subtitle, place.lat, place.lon))
                        invalidate()
                    }
                    .build()
            )
        }

        return ListTemplate.Builder()
            .setTitle("MonoBeam")
            .setHeaderAction(Action.APP_ICON)
            .setSingleList(listBuilder.build())
            .build()
    }
}
