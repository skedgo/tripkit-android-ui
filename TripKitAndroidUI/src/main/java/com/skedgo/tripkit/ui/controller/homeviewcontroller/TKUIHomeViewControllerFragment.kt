package com.skedgo.tripkit.ui.controller.homeviewcontroller

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.viewModels
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.Observer
import androidx.lifecycle.lifecycleScope
import com.araujo.jordan.excuseme.ExcuseMe
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.skedgo.geocoding.LatLng
import com.skedgo.rxtry.Failure
import com.skedgo.rxtry.Success
import com.skedgo.tripkit.common.model.location.Location
import com.skedgo.tripkit.common.model.stop.ScheduledStop
import com.skedgo.tripkit.model.ViewTrip
import com.skedgo.tripkit.routing.Trip
import com.skedgo.tripkit.routing.TripGroup
import com.skedgo.tripkit.routing.TripSegment
import com.skedgo.tripkit.ui.R
import com.skedgo.tripkit.ui.TripKitUI
import com.skedgo.tripkit.ui.controller.ControllerDataProvider
import com.skedgo.tripkit.ui.controller.ViewControllerEvent
import com.skedgo.tripkit.ui.controller.ViewControllerEventBus
import com.skedgo.tripkit.ui.controller.locationsearchcontroller.TKUIFavoritesSuggestionProvider
import com.skedgo.tripkit.ui.controller.locationsearchcontroller.TKUILocationSearchViewControllerFragment
import com.skedgo.tripkit.ui.controller.poidetails.TKUIPoiDetailsFragment
import com.skedgo.tripkit.ui.controller.routeviewcontroller.TKUIRouteFragment
import com.skedgo.tripkit.ui.controller.timetableviewcontroller.TKUITimetableControllerFragment
import com.skedgo.tripkit.ui.controller.tripdetailsviewcontroller.TKUITripDetailsViewControllerFragment
import com.skedgo.tripkit.ui.controller.trippreviewcontroller.TKUITripPreviewFragment
import com.skedgo.tripkit.ui.controller.tripresultcontroller.TKUITripResultsFragment
import com.skedgo.tripkit.ui.controller.utils.LocationField
import com.skedgo.tripkit.ui.controller.utils.actionhandler.TKUIActionButtonHandlerFactory
import com.skedgo.tripkit.ui.core.BaseFragment
import com.skedgo.tripkit.ui.core.addTo
import com.skedgo.tripkit.ui.core.module.ViewModelFactory
import com.skedgo.tripkit.ui.core.permissions.foregroundLocationPermission
import com.skedgo.tripkit.ui.databinding.FragmentTkuiHomeViewControllerBinding
import com.skedgo.tripkit.ui.dialog.UpdateModalDialog
import com.skedgo.tripkit.ui.locationpointer.LocationPointerFragment
import com.skedgo.tripkit.ui.poidetails.PoiDetailsMapContributor
import com.skedgo.tripkit.ui.map.home.TripKitMapFragment
import com.skedgo.tripkit.ui.model.TimetableEntry
import com.skedgo.tripkit.ui.payment.PaymentData
import com.skedgo.tripkit.ui.search.FixedSuggestions
import com.skedgo.tripkit.ui.tripresult.TripResultMapContributor
import com.skedgo.tripkit.ui.tripresult.stableKey
import com.skedgo.tripkit.ui.trippreview.TripPreviewSharedViewModel
import com.skedgo.tripkit.ui.utils.observe
import com.skedgo.tripkit.ui.trippreview.TripPreviewHeaderFragment
import com.skedgo.tripkit.ui.trippreview.TripPreviewPagerListener
import com.skedgo.tripkit.ui.utils.deFocusAndHideKeyboard
import com.skedgo.tripkit.ui.utils.hideKeyboard
import com.skedgo.tripkit.ui.utils.isPermissionGranted
import com.skedgo.tripkit.ui.utils.replaceFragment
import com.skedgo.tripkit.ui.utils.showConfirmationPopUpDialog
import com.skedgo.tripkit.checkIfLocationProviderIsEnabled
import io.reactivex.Completable
import io.reactivex.Observable
import io.reactivex.android.schedulers.AndroidSchedulers
import io.reactivex.subjects.PublishSubject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import timber.log.Timber
import java.util.concurrent.TimeUnit
import javax.inject.Inject

class TKUIHomeViewControllerFragment :
    BaseFragment<FragmentTkuiHomeViewControllerBinding>() {

    @Inject
    lateinit var viewModelFactory: ViewModelFactory

    @Inject
    lateinit var eventBus: ViewControllerEventBus

    private val viewModel: TKUIHomeViewControllerViewModel by viewModels { viewModelFactory }

    lateinit var mapFragment: TripKitMapFragment
    lateinit var map: GoogleMap
    lateinit var locationPointerFragment: LocationPointerFragment
    lateinit var bottomSheetFragment: TKUIHomeBottomSheetFragment
    lateinit var bottomSheetBehavior: BottomSheetBehavior<FrameLayout>

    private var bottomSheetVisibilityCallback: ((Int) -> Unit)? = null
    private var lastMapBottomPadding: Int? = null
    private var restoredSheetState: Int? = null
    var defaultLocation: LatLng? = null

    private var fixedSuggestionsProvider = TKUIHomeViewFixedSuggestionsProvider()

    private var tripSegmentOnPreview: TripSegment? = null
    private var tripGroupOnPreview: TripGroup? = null
    private var updateModalDialog: UpdateModalDialog? = null
    private val bottomSheetOffset = MutableLiveData(0)

    private var poiDetailsMapContributor: PoiDetailsMapContributor? = null
    private val previewSelection: TripPreviewSharedViewModel by viewModels()
    private var previewMapContributor: TripResultMapContributor? = null
    private var previewMapTripKey: String? = null

    private fun showPreviewTripOnMap(trip: Trip, groups: List<TripGroup>) {
        if (!::mapFragment.isInitialized) return
        val group = trip.group ?: groups.firstOrNull { group -> group.trips?.any { it.uuid == trip.uuid } == true } ?: return
        val contributor = previewMapContributor ?: TripResultMapContributor().also {
            it.initialize()
            previewMapContributor = it
        }
        val attached = mapFragment.getContributor() === contributor
        if (!attached) {
            mapFragment.setShowMarkers(false, null)
            mapFragment.setContributor(contributor)
        }
        val key = "${group.uuid()}:${trip.stableKey ?: trip.uuid}"
        contributor.setTripGroupId(group.uuid(), trip.tripId,
            skipCamera = attached && previewMapTripKey == key, tripKey = trip.stableKey)
        previewMapTripKey = key
        previewSelection.pageIndex.value?.let { selection ->
            trip.segmentList.firstOrNull { it.segmentId == selection.first }?.let(contributor::focusTripLine)
        }
    }

    internal fun focusPreviewSegment(segmentId: Long) {
        if (!::bottomSheetFragment.isInitialized) return
        val preview = bottomSheetFragment.getFragmentByTag(TKUITripPreviewFragment.TAG) as? TKUITripPreviewFragment ?: return
        if (!preview.isVisible) return
        preview.latestTrip?.segmentList?.firstOrNull { it.segmentId == segmentId }
            ?.let {
                previewMapContributor?.focusTripLine(it)
                adjustHalfExpandedMapRoom()
            }
    }

    private fun clearPreviewMapContributor() {
        val contributor = previewMapContributor ?: return
        if (::mapFragment.isInitialized && mapFragment.getContributor() === contributor) {
            mapFragment.setContributor(null)
        }
        previewMapContributor = null
        previewMapTripKey = null
    }

    override fun onDestroyView() {
        mapViewportLayoutHost?.viewTreeObserver?.takeIf { it.isAlive }
            ?.removeOnGlobalLayoutListener(mapViewportLayoutListener)
        mapViewportLayoutHost = null
        clearPreviewMapContributor()
        super.onDestroyView()
    }

    private var showMyLocationButtonWithoutPermission = false

    private var onBackPressOnEmptyBottomSheetCallback: ((OnBackPressedCallback) -> Unit)? = null

    /**
     * Listener for TKUILocationSearchViewControllerFragment actions
     */
    private val searchCardListener =
        object : TKUILocationSearchViewControllerFragment.TKUILocationSearchViewControllerListener {
            override fun onLocationSelected(location: Location) {
                routeLocation(location)
            }

            override fun onFixedSuggestionSelected(any: Any) {
                handleSuggestionAction(any)
            }

            override fun onCitySelected(location: Location) {
                handleCitySelected(location)
            }

            override fun onInfoSelected(location: Location) {
                loadPoiDetails(location)
            }
        }

    override val layoutRes: Int
        get() = R.layout.fragment_tkui_home_view_controller

    override val observeAccessibility: Boolean
        get() = false

    override fun getDefaultViewForAccessibility(): View? = null

    override fun onAttach(context: Context) {
        TripKitUI.getInstance().controllerComponent().inject(this)
        super.onAttach(context)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        arguments?.let {
            if (it.containsKey("tkui_lat")) defaultLocation = LatLng(it.getDouble("tkui_lat"), it.getDouble("tkui_lon"))
            showMyLocationButtonWithoutPermission = it.getBoolean("tkui_show_location")
        }
        restoredSheetState = savedInstanceState?.getInt("tkui_sheet_state")
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (::bottomSheetBehavior.isInitialized) outState.putInt("tkui_sheet_state", bottomSheetBehavior.state)
    }

    override fun onCreated(savedInstance: Bundle?) {

        ControllerDataProvider.suggestionProvider = fixedSuggestionsProvider

        initBinding()
        initViews()
        initMap()
        handleBackPress()
    }

    override fun onResume() {
        super.onResume()
        initObservers()
        observeMapViewport()
        if (::map.isInitialized) reconnectRestoredCards()
        if (::bottomSheetFragment.isInitialized) {
            bottomSheetVisibilityCallback?.invoke(if (bottomSheetFragment.childFragmentManager.backStackEntryCount > 0) 1 else 0)
        }
    }

    private fun handleBackPress() {
        requireActivity().onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (viewModel.state.value?.isChooseOnMap == true) {
                        viewModel.toggleChooseOnMap(false)
                    } else if (bottomSheetFragment.childFragmentManager.backStackEntryCount > 0) {
                        handleCloseAction()
                    } else {
                        onBackPressOnEmptyBottomSheetCallback?.invoke(this)
                    }
                }
            }
        )
    }

    private fun initBinding() {
        binding.lifecycleOwner = viewLifecycleOwner
        binding.viewModel = viewModel
    }

    /**
     * Initialize map (@see com.skedgo.tripkit.ui.map.home.TripKitMapFragment)
     * Check and set if default location is available
     * Check and set my location button visibility
     */
    private fun initMap() {
        mapFragment = childFragmentManager.findFragmentById(R.id.mapFragment) as TripKitMapFragment
        mapFragment.setCameraObstructions(binding.topSheet, binding.standardBottomSheet, binding.ivMyLocation)
        mapFragment.getMapAsync {
            map = it
            lastMapBottomPadding = null
            applyMapPadding(binding.standardBottomSheet)
            reconnectRestoredCards()

            if (restoredSheetState != null) {
                viewModel.setMyLocationButtonVisible(showMyLocationButtonWithoutPermission ||
                    requireContext().isPermissionGranted(requireContext().foregroundLocationPermission()))
            } else if (requireContext().isPermissionGranted(requireContext().foregroundLocationPermission())) {
                mapFragment.animateToMyLocation()
                viewModel.setMyLocationButtonVisible(true)
            } else {
                viewModel.setMyLocationButtonVisible(showMyLocationButtonWithoutPermission)
                defaultLocation?.let { location ->
                    moveMapToDefaultLocation(location)
                }
            }
            setupLocationPointerFragment()
        }

        mapFragment.setOnInfoWindowClickListener { location ->
            if (location is ScheduledStop) {
                // Show timetable
                loadTimetable(location)
            } else {
                loadPoiDetails(location)
            }
        }

        locationPointerFragment =
            childFragmentManager.findFragmentById(R.id.locationPointerFragment) as LocationPointerFragment

        setupPinLocationListener()
    }

    private fun setupPinLocationListener() {
        mapFragment.pinLocationSelectedListener = { pinnedLocation, type ->
            if (mapFragment.pinnedOriginLocation == null) {
                checkLocationPermission { granted ->
                    if (granted) {
                        viewModel.getUserGeoPoint {
                            when (it) {
                                is Success -> {
                                    val currentLocation = it.invoke()
                                    mapFragment.addOriginDestinationMarker(0, currentLocation)
                                    mapFragment.addOriginDestinationMarker(1, pinnedLocation)
                                    routeLocation(currentLocation, pinnedLocation)
                                }
                                is Failure -> routeLocation(
                                    pinnedLocation
                                )
                            }
                        }
                    } else {
                        routeLocation(pinnedLocation)
                    }
                }
            } else {
                mapFragment.addOriginDestinationMarker(type, pinnedLocation)

                mapFragment.pinnedOriginLocation?.let { originLocation ->
                    mapFragment.pinnedDepartureLocation?.let { departureLocation ->
                        routeLocation(
                            originLocation,
                            departureLocation
                        )
                    }
                }
            }

            mapFragment.updatePinForType()
        }

        mapFragment.enablePinLocationOnClick = true
    }


    private var mapViewportLayoutHost: View? = null
    private val mapViewportLayoutListener = android.view.ViewTreeObserver.OnGlobalLayoutListener {
        adjustHalfExpandedMapRoom()
        applyMapPadding(binding.standardBottomSheet)
        if (::mapFragment.isInitialized)
            (mapFragment.getContributor() as? TripResultMapContributor)?.onViewportChanged()
    }

    internal fun observeMapViewport() {
        val host = binding.mainLayout
        if (mapViewportLayoutHost === host) return
        mapViewportLayoutHost?.viewTreeObserver?.takeIf { it.isAlive }
            ?.removeOnGlobalLayoutListener(mapViewportLayoutListener)
        mapViewportLayoutHost = host
        // Child layout callbacks run before BottomSheetBehavior applies its final offset.
        // Measure after the whole traversal, including same-state card replacements.
        host.viewTreeObserver.addOnGlobalLayoutListener(mapViewportLayoutListener)
    }

    private fun adjustHalfExpandedMapRoom() {
        if (!::bottomSheetBehavior.isInitialized ||
            bottomSheetBehavior.state != BottomSheetBehavior.STATE_HALF_EXPANDED) return
        val height = binding.mainLayout.height
        if (height < 2) return
        val contributor = if (::mapFragment.isInitialized)
            mapFragment.getContributor() as? TripResultMapContributor else null
        val requiredMapHeight = if (contributor != null && binding.topSheet.isVisible)
            binding.topSheet.bottom + 2 * binding.mainLayout.resources.getDimensionPixelSize(R.dimen.spacing_normal) + contributor.minimumViewportHeight
            else 0
        // Match the fitter clearance around both header and sheet, plus marker/camera margins.
        // Keep the normal half sheet whenever it fits, and never shrink below its existing peek.
        // One extra pixel avoids rounding the behavior offset above the required map boundary.
        val sheetHeight = maxOf(bottomSheetBehavior.peekHeight, height - requiredMapHeight - 1)
            .coerceIn(1, height / 2)
        val ratio = sheetHeight.toFloat() / height
        if (bottomSheetBehavior.halfExpandedRatio != ratio) {
            bottomSheetBehavior.halfExpandedRatio = ratio
            binding.standardBottomSheet.requestLayout()
        }
    }

    private fun applyMapPadding(sheet: View): Boolean {
        if (!::map.isInitialized) return false
        val bottom = if (sheet.isVisible) controllerMapBottomPadding(binding.mainLayout.height, sheet.top) else 0
        if (lastMapBottomPadding == bottom) return false
        lastMapBottomPadding = bottom
        map.setPadding(0, 0, 0, bottom)
        return true
    }

    private fun reconnectRestoredCards() {
        if (!bottomSheetFragment.isAdded) return
        bottomSheetFragment.childFragmentManager.fragments.forEach { card ->
            when (card) {
                is TKUILocationSearchViewControllerFragment -> card.reconnectListener(searchCardListener)
                is TKUITripDetailsViewControllerFragment -> {
                    if (card.isVisible) {
                        card.tripKitMapFragment = mapFragment
                        card.settled()
                    }
                }
                is TKUITripPreviewFragment -> if (card.isVisible) {
                    card.setOnCloseButtonListener { handleCloseAction() }
                    card.reconnectHost(initTripPreviewPagerFragmentListener()) { headers ->
                        (childFragmentManager.findFragmentByTag(TripPreviewHeaderFragment.TAG) as? TripPreviewHeaderFragment)
                            ?.setHeaderItems(headers)
                        binding.topSheet.visibility = View.VISIBLE
                    }
                }
            }
        }
    }

    private fun ensurePoiDetailsMapContributor(): PoiDetailsMapContributor {
        val existing = poiDetailsMapContributor
        if (existing != null) {
            if (mapFragment.getContributor() !== existing) {
                mapFragment.setContributor(existing)
            }
            applyMarkerOffset(existing)
            return existing
        }

        val contributor = PoiDetailsMapContributor().also {
            it.initialize()
        }
        poiDetailsMapContributor = contributor
        mapFragment.setShowMarkers(false, null)
        mapFragment.setContributor(contributor)
        applyMarkerOffset(contributor)
        return contributor
    }

    private fun clearPoiDetailsContributor() {
        val contributor = poiDetailsMapContributor ?: return
        if (mapFragment.getContributor() === contributor) {
            mapFragment.setContributor(null)
            mapFragment.restorePoiMarkersState()
        }
        poiDetailsMapContributor = null
    }

    private fun applyMarkerOffset(contributor: PoiDetailsMapContributor) {
        val offset = bottomSheetOffset.value ?: bottomSheetBehavior.peekHeight
        if (offset > 0) {
            contributor.setMarkerVerticalOffset(offset)
        }
    }

    private fun loadTimetable(stop: ScheduledStop) {
        clearPoiDetailsContributor()
        val fragment = TKUITimetableControllerFragment.newInstance(
            stop,
            mapFragment
        )

        val timetableFragment = bottomSheetFragment
            .childFragmentManager
            .findFragmentByTag(TKUITimetableControllerFragment.TAG)

        if (timetableFragment != null && timetableFragment is TKUITimetableControllerFragment) {
            timetableFragment.updateData(stop)
            if (!timetableFragment.isVisible) {
                bottomSheetFragment
                    .childFragmentManager
                    .popBackStackImmediate(TKUITimetableControllerFragment.TAG, 0)
            }
        } else {
            updateBottomSheetFragment(fragment, TKUITimetableControllerFragment.TAG)
        }

        if (viewModel.state.value?.isChooseOnMap == true) {
            activity?.onBackPressed()
            viewModel.toggleChooseOnMap(false)
        }

        bottomSheetBehavior.state = BottomSheetBehavior.STATE_HALF_EXPANDED
    }

    private fun loadPoiDetails(
        location: Location?,
        isRouting: Boolean = false,
        isDeparture: Boolean = false
    ) {

        location?.let {
            val contributor = ensurePoiDetailsMapContributor()
            contributor.setLocation(it)

            val fragmentByTag = bottomSheetFragment.getFragmentByTag(TKUIPoiDetailsFragment.TAG)

            if (fragmentByTag != null && fragmentByTag is TKUIPoiDetailsFragment && fragmentByTag.isVisible) {
                fragmentByTag.mapContributor = contributor
                fragmentByTag.updateData(it)
            } else {
                val fragment = TKUIPoiDetailsFragment
                    .newInstance(it, isRouting, isDeparture)
                fragment.mapContributor = contributor

                updateBottomSheetFragment(
                    fragment, TKUIPoiDetailsFragment.TAG, BottomSheetBehavior.STATE_HALF_EXPANDED
                )
            }
        }
    }

    private var isFromChooseOnMap = false

    private fun setupLocationPointerFragment() {
        locationPointerFragment.setMap(
            map,
            object : LocationPointerFragment.LocationPointerListener {
                override fun onDone(
                    location: Location,
                    field: LocationField
                ) {
                    eventBus.publish(ViewControllerEvent.OnLocationChosen(location, field))
                }

                override fun loadPoiDetails(location: Location) {
                    isFromChooseOnMap = true
                    viewModel.toggleChooseOnMap(false)
                    eventBus.publish(ViewControllerEvent.OnViewPoiDetails(location))
                }

                override fun onClose() {
                    viewModel.toggleChooseOnMap(false)
                }
            })
    }

    private fun routeLocation(
        origin: Location,
        destination: Location? = null
    ) {
        clearPoiDetailsContributor()
        val routeFragment = TKUIRouteFragment.newInstance(
            map.projection.visibleRegion.latLngBounds,
            map.cameraPosition.target,
            origin = if (destination == null) null else origin,
            destination = destination ?: origin
        )

        updateBottomSheetFragment(
            routeFragment, TKUIRouteFragment.TAG, BottomSheetBehavior.STATE_EXPANDED
        )
    }

    private fun initViews() {
        initBottomSheet()
        binding.topSheet.addOnLayoutChangeListener { header, _, _, _, _, _, _, _, _ ->
            if (header.isVisible) bottomSheetBehavior.expandedOffset = header.bottom
            (mapFragment.getContributor() as? TripResultMapContributor)?.onViewportChanged()
        }
        binding.ivMyLocation.setOnClickListener {
            mapFragment.animateToMyLocation()
        }


    }

    fun loadSearchCardFragment() {
        if (this::map.isInitialized) {
            val bounds = map.projection.visibleRegion.latLngBounds
            val near = map.cameraPosition.target
            fixedSuggestionsProvider.showCurrentLocation = false
            val locationSearchFragment = TKUILocationSearchViewControllerFragment
                .newInstance(bounds, near, fixedSuggestionsProvider, searchCardListener)

            updateBottomSheetFragment(
                locationSearchFragment,
                TKUILocationSearchViewControllerFragment.TAG,
                BottomSheetBehavior.STATE_EXPANDED
            )
        }
    }

    private fun updateBottomSheetFragment(
        fragment: Fragment,
        tag: String,
        state: Int = BottomSheetBehavior.STATE_HALF_EXPANDED
    ) {
        if (fragment !is TKUIPoiDetailsFragment) {
            isFromChooseOnMap = false
        }

        bottomSheetBehavior.peekHeight =
            resources.getDimensionPixelSize(R.dimen.bottom_sheet_peek_height)
        binding.standardBottomSheet.visibility = View.VISIBLE
        bottomSheetFragment.update(fragment, tag)
        bottomSheetBehavior.state = state
        mapFragment.enablePinLocationOnClick =
            tag == TKUILocationSearchViewControllerFragment.TAG || tag == TKUIRouteFragment.TAG

        updateFabMyLocationAnchor(binding.standardBottomSheet.id, Gravity.TOP or Gravity.END)
    }

    private fun initBottomSheet() {

        val sheetListener = object :
            TKUIHomeBottomSheetFragment.TKUIHomeBottomSheetListener {
            override fun refreshMap() {
                clearPoiDetailsContributor()
                mapFragment.refreshMap(map)
                bottomSheetBehavior.state = BottomSheetBehavior.STATE_COLLAPSED
                binding.standardBottomSheet.visibility = View.GONE
            }

            override fun removePinnedLocationMarker() {
                mapFragment.removePinnedLocationMarker()
            }

            override fun reloadMapMarkers() {
                // Use the new restoration method to properly restore previous state
                mapFragment.restorePoiMarkersState()

                Observable.timer(500, TimeUnit.MILLISECONDS)
                    .observeOn(AndroidSchedulers.mainThread())
                    .subscribe {
                        map.animateCamera(CameraUpdateFactory.zoomTo(16.0f))
                    }
                    .addTo(autoDisposable)
            }

            override fun onFragmentPopped() {
                (bottomSheetFragment.getFragmentByTag(TKUITripDetailsViewControllerFragment.TAG) as? TKUITripDetailsViewControllerFragment)
                    ?.takeIf { it.isVisible }?.settled()
                val searchFragment = bottomSheetFragment
                    .getFragmentByTag(
                        TKUILocationSearchViewControllerFragment.TAG
                    )
                if (searchFragment?.isVisible == true) {
                    (searchFragment as TKUILocationSearchViewControllerFragment)
                        .updateSuggestionProviderCurrentLocation(false)
                }

                mapFragment.enablePinLocationOnClick = when {
                    bottomSheetFragment.childFragmentManager.backStackEntryCount <= 1 -> true
                    bottomSheetFragment.getFragmentByTag(
                        TKUIRouteFragment.TAG
                    )?.isVisible == true -> true
                    else -> false
                }
            }
        }
        bottomSheetFragment = childFragmentManager.findFragmentById(R.id.standardBottomSheet) as? TKUIHomeBottomSheetFragment
            ?: TKUIHomeBottomSheetFragment.newInstance(sheetListener).also {
                childFragmentManager.beginTransaction().replace(R.id.standardBottomSheet, it).commit()
            }
        bottomSheetFragment.reconnectListener(sheetListener)

        bottomSheetBehavior = BottomSheetBehavior.from(binding.standardBottomSheet)
        bottomSheetBehavior.isFitToContents = false
        bottomSheetBehavior.isDraggable = true
        val hasCards = bottomSheetFragment.isAdded && bottomSheetFragment.childFragmentManager.backStackEntryCount > 0
        bottomSheetBehavior.peekHeight = if (hasCards) resources.getDimensionPixelSize(R.dimen.bottom_sheet_peek_height) else 0
        bottomSheetBehavior.state = restoredSheetState?.takeIf {
            it == BottomSheetBehavior.STATE_EXPANDED || it == BottomSheetBehavior.STATE_HALF_EXPANDED || it == BottomSheetBehavior.STATE_COLLAPSED
        } ?: BottomSheetBehavior.STATE_COLLAPSED
        binding.standardBottomSheet.let { frameLayout ->
            frameLayout.layoutParams = frameLayout.layoutParams.apply {
                height = ViewGroup.LayoutParams.MATCH_PARENT
            }
        }

        binding.standardBottomSheet.isVisible = hasCards
        addBottomSheetCallback()
    }

    private fun addBottomSheetCallback() {
        bottomSheetBehavior.addBottomSheetCallback(object :
            BottomSheetBehavior.BottomSheetCallback() {
            override fun onStateChanged(bottomSheet: View, newState: Int) {
                if (::map.isInitialized && newState != BottomSheetBehavior.STATE_DRAGGING && newState != BottomSheetBehavior.STATE_SETTLING) {
                    val center = map.cameraPosition.target
                    if (applyMapPadding(bottomSheet)) map.moveCamera(CameraUpdateFactory.newLatLng(center))
                    (mapFragment.getContributor() as? TripResultMapContributor)?.onViewportChanged()
                }
            }

            override fun onSlide(bottomSheet: View, slideOffset: Float) {
                bottomSheetOffset.value = binding.mainLayout.bottom - bottomSheet.top
                if (bottomSheetBehavior.state == BottomSheetBehavior.STATE_DRAGGING) {
                    requireContext().deFocusAndHideKeyboard(requireActivity().currentFocus ?: view?.rootView)
                }
                // Moving the camera on every frame cancels viewport requests and overrides manual pan.
                applyMapPadding(bottomSheet)
            }
        })
    }

    private fun initObservers() {
        viewLifecycleOwner.observe(previewSelection.pageIndex) { selection ->
            if (selection != null) focusPreviewSegment(selection.first)
        }
        eventBus.apply {
            listen(
                ViewControllerEvent.OnLocationSuggestionSelected::class.java
            ).subscribe {
                handleSuggestionAction(it.suggestion)
            }.addTo(autoDisposable)

            listen(
                ViewControllerEvent.OnCloseAction::class.java
            ).subscribe {
                handleCloseAction()
            }.addTo(autoDisposable)

            listen(
                ViewControllerEvent.OnChooseOnMap::class.java
            ).subscribe {
                onChooseOnMap(it.locationField)
            }.addTo(autoDisposable)

            listen(
                ViewControllerEvent.OnLocationChosen::class.java
            ).subscribe {
                viewModel.toggleChooseOnMap(false)
                if (bottomSheetFragment
                        .getFragmentByTag(
                            TKUILocationSearchViewControllerFragment.TAG
                        )?.isVisible == true || bottomSheetFragment
                        .getFragmentByTag(
                            TKUIPoiDetailsFragment.TAG
                        )?.isVisible == true
                ) {
                    routeLocation(it.location)
                }
            }.addTo(autoDisposable)

            listen(
                ViewControllerEvent.OnGetRouteTripResults::class.java
            ).subscribe {
                getRouteTrips(it.origin, it.destination)
            }.addTo(autoDisposable)

            listen(
                ViewControllerEvent.OnRouteFromCurrentLocation::class.java
            ).subscribe {
                routeFromCurrentLocation(it.location)
            }.addTo(autoDisposable)

            listen(
                ViewControllerEvent.OnViewTrip::class.java
            ).subscribe {
                loadTrip(it.viewTrip, it.tripGroupList)
            }.addTo(autoDisposable)

            listen(
                ViewControllerEvent.OnBottomSheetFragmentCountUpdate::class.java
            ).subscribe {
                if (it.count > 0) {
                    bottomSheetVisibilityCallback?.invoke(1)
                } else {
                    updateFabMyLocationAnchor(
                        binding.mapFragmentParent.id,
                        Gravity.BOTTOM or Gravity.END
                    )
                    bottomSheetBehavior.peekHeight = 0
                    bottomSheetVisibilityCallback?.invoke(0)
                }
            }.addTo(autoDisposable)

            listen(ViewControllerEvent.OnTripSegmentClicked::class.java)
                .subscribe {
                    loadTripPreview(it.tripSegment, it.tripSegment.segmentId)
                }.addTo(autoDisposable)

            listen(ViewControllerEvent.OnTripSegmentDataSetChange::class.java)
                .subscribe {
                    reloadTripPreview(it.tripSegment, it.trip)
                }.addTo(autoDisposable)

            listen(ViewControllerEvent.OnTripPrimaryActionClick::class.java)
                .subscribe {
                    loadTripPreview(it.tripSegment, it.tripSegment.segmentId)
                }.addTo(autoDisposable)

            listen(ViewControllerEvent.OnViewPoiDetails::class.java)
                .subscribe {
                    val currentBottomSheetFragment =
                        bottomSheetFragment.getFragmentByTag(TKUIRouteFragment.TAG)
                    if (currentBottomSheetFragment is TKUIRouteFragment && currentBottomSheetFragment.isVisible) {
                        loadPoiDetails(
                            it.location,
                            true,
                            currentBottomSheetFragment.getLocationField() == LocationField.ORIGIN
                        )
                    } else {
                        loadPoiDetails(it.location)
                    }
                }.addTo(autoDisposable)

            listen(ViewControllerEvent.OnUpdateBottomSheetState::class.java)
                .subscribe {
                    bottomSheetBehavior.state = it.state
                }.addTo(autoDisposable)
        }

        bottomSheetOffset.observe(
            viewLifecycleOwner,
            Observer { offset ->
                if (offset > 0) {
                    poiDetailsMapContributor?.setMarkerVerticalOffset(offset)
                }
            }
        )

    }

    private fun updateFabMyLocationAnchor(anchorId: Int, anchorGravity: Int) {
        val layoutParams = binding.ivMyLocation.layoutParams as CoordinatorLayout.LayoutParams
        if (layoutParams.anchorId == anchorId) {
            return
        }
        layoutParams.anchorId = anchorId
        layoutParams.anchorGravity = anchorGravity
        binding.ivMyLocation.layoutParams = layoutParams
    }

    private fun handleCloseAction() {
        clearPreviewMapContributor()
        clearPoiDetailsContributor()

        if (isFromChooseOnMap) {
            isFromChooseOnMap = false
            viewModel.toggleChooseOnMap(true)
        }

        bottomSheetFragment.popActiveFragment()

        if (childFragmentManager.findFragmentByTag(TripPreviewHeaderFragment.TAG) != null &&
            binding.topSheet.isVisible
        ) {
            bottomSheetBehavior.expandedOffset = 0
            binding.topSheet.visibility = View.GONE
            childFragmentManager.popBackStack(
                TripPreviewHeaderFragment.TAG,
                FragmentManager.POP_BACK_STACK_INCLUSIVE
            )
        }
    }

    private fun routeFromCurrentLocation(destination: Location?) {
        if (destination == null) {
            return
        }

        checkLocationPermission { granted ->
            if (granted) {
                viewModel.getUserGeoPoint {
                    when (it) {
                        is Success -> getRouteTrips(it.invoke(), destination, false)
                        is Failure -> Timber.d(getString(R.string.could_not_get_location))
                    }
                }
            }
        }
    }

    private fun checkLocationPermission(callback: (Boolean) -> Unit) {
        // First check if device location is enabled
        if (!requireContext().checkIfLocationProviderIsEnabled()) {
            requireContext().showConfirmationPopUpDialog(
                title = getString(R.string.location_services_required),
                message = getString(R.string.device_location_is_turned_off),
                positiveLabel = getString(R.string.settings),
                positiveCallback = {
                    val intent = Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
                    startActivity(intent)
                }
            )
            return
        }

        val permission = requireContext().foregroundLocationPermission()
        ExcuseMe.couldYouGive(this)
            .permissionFor(permission) {
                callback.invoke(permission in it.granted)
            }
    }

    private fun getRouteTrips(
        origin: Location,
        destination: Location,
        fromRouteCard: Boolean = true
    ) {
        requireContext().deFocusAndHideKeyboard(requireActivity().currentFocus ?: view?.rootView)
        val tripResultsFragment =
            TKUITripResultsFragment.newInstance(
                origin,
                destination,
                fromRouteCard
            )


        updateBottomSheetFragment(
            tripResultsFragment, TKUITripResultsFragment.TAG,
            BottomSheetBehavior.STATE_EXPANDED
        )
    }

    private fun handleSuggestionAction(action: Any) {
        if (action is FixedSuggestions) {
            viewModel.handleFixedSuggestionAction(action)
        }
    }

    private fun handleCitySelected(location: Location) {
        bottomSheetFragment.popActiveFragment()
        mapFragment.moveToLatLng(
            LatLng(location.lat, location.lon)
        )
        if (bottomSheetBehavior.state != BottomSheetBehavior.STATE_HALF_EXPANDED) {
            bottomSheetBehavior.state = BottomSheetBehavior.STATE_HALF_EXPANDED
        }
    }

    private fun moveMapToDefaultLocation(location: LatLng) {
        Completable.complete()
            .delay(2, TimeUnit.SECONDS)
            .observeOn(AndroidSchedulers.mainThread())
            .doOnComplete {
                mapFragment.moveToLatLng(location)
            }.subscribe().addTo(autoDisposable)
    }

    private fun onChooseOnMap(locationField: LocationField = LocationField.NONE) {
        locationPointerFragment.setLocationField(locationField)
        viewModel.toggleChooseOnMap(true)
    }

    private fun loadTrip(trip: ViewTrip, tripGroupList: List<TripGroup>) {
        clearPoiDetailsContributor()
        val fragment = TKUITripDetailsViewControllerFragment.newInstance(
            trip,
            tripGroupList
        )
        setupTripFragment(fragment, null)
    }

    private fun setupTripFragment(
        fragment: TKUITripDetailsViewControllerFragment,
        segment: TripSegment?
    ) {
        fragment.tripKitMapFragment = mapFragment
        fragment.initialTripSegment = segment

        updateBottomSheetFragment(
            fragment,
            TKUITripDetailsViewControllerFragment.TAG
        )

        if (bottomSheetBehavior.state == BottomSheetBehavior.STATE_HALF_EXPANDED) {
            fragment.initializationRelay.observeOn(AndroidSchedulers.mainThread())
                .subscribe {
                    fragment.settled()
                }.addTo(autoDisposable)
        }

        // We only want to set the map contributor after the fragment has settled into the half-expanded state, otherwise it messes
        // up the camera animation zooming in on the first selected trip in the pager.
        val bottomSheetCallback = object : BottomSheetBehavior.BottomSheetCallback() {
            override fun onStateChanged(bottomSheet: View, newState: Int) {
                if (newState == BottomSheetBehavior.STATE_HALF_EXPANDED) {
                    fragment.settled()
                    bottomSheetBehavior.removeBottomSheetCallback(this)
                }
            }

            override fun onSlide(bottomSheet: View, slideOffset: Float) {}
        }
        bottomSheetBehavior.addBottomSheetCallback(bottomSheetCallback)
    }

    private fun loadTripPreview(
        tripSegment: TripSegment,
        segmentId: Long,
        fromTripAction: Boolean = false
    ) {
        clearPoiDetailsContributor()
        val paymentDataStream = PublishSubject.create<PaymentData>()
        val ticketActionStream = PublishSubject.create<String>()

        tripSegmentOnPreview = tripSegment

        val headerFragment =
            TripPreviewHeaderFragment.newInstance(
                tripSegment.trip?.hideExactTimes == true ||
                    tripSegment.trip?.segmentList?.any { it.isHideExactTimes } ?: false
            )
        replaceFragment(headerFragment, TripPreviewHeaderFragment.TAG, R.id.topSheet, false)

        val fragment = TKUITripPreviewFragment.newInstance(
            tripSegment.trip?.group!!.uuid(),
            tripSegment.trip!!.uuid, segmentId,
            initTripPreviewPagerFragmentListener(),
            fromTripAction,
            paymentDataStream,
            ticketActionStream
        ) {
            headerFragment.setHeaderItems(it)
            binding.topSheet.visibility = View.VISIBLE
            mapFragment.setSettingsButtonVisibility(false)
        }

        fragment.arguments?.apply {
            putString("tkui_trip_key", tripSegment.trip?.stableKey)
            putLong("tkui_trip_numeric", tripSegment.trip?.tripId ?: 0L)
        }
        fragment.setOnCloseButtonListener { handleCloseAction() }
        updateBottomSheetFragment(fragment, TKUITripPreviewFragment.TAG)

    }

    //TODO breakdown the function and move all the logic to the viewmodel
    private fun initTripPreviewPagerFragmentListener(): TripPreviewPagerListener {
        return object : TripPreviewPagerListener {
            override fun onServiceActionButtonClicked(
                _tripSegment: TripSegment?,
                action: String?
            ) {
            }

            override fun onTimetableEntryClicked(
                tripSegment: TripSegment?,
                scope: CoroutineScope,
                entry: TimetableEntry
            ) {
                // Replaced by [viewTimetableEntry] and [showUpdateLoader]
            }

            override fun viewTimetableEntry(
                tripGroup: TripGroup,
                trip: Trip,
                segment: TripSegment
            ) {
                eventBus.publish(
                    ViewControllerEvent.OnTripSegmentDataSetChange(
                        trip,
                        segment
                    )
                )
                tripGroupOnPreview = tripGroup
                reloadTrip(tripGroup)
            }

            override fun reportPlannedTrip(trip: Trip?, tripGroups: List<TripGroup>) {
                trip?.let {
                    showPreviewTripOnMap(it, tripGroups)
                    eventBus.publish(ViewControllerEvent.OnReportPlannedTrip(tripGroups, it))
                }
            }

            override fun onBottomSheetResize(): MutableLiveData<Int> {
                return bottomSheetOffset
            }

            override fun onRestartHomePage() {}

            override fun onExternalActionButtonClicked(action: String?) {}

            override fun onToggleBottomSheetDrag(isDraggable: Boolean) {
                bottomSheetBehavior.isDraggable = isDraggable
                if (!isDraggable) {
                    bottomSheetBehavior.state = BottomSheetBehavior.STATE_EXPANDED
                }
            }

            override fun getCurrentPagerItemType(): Int {
                val fragment = bottomSheetFragment.getFragmentByTag(TKUITripPreviewFragment.TAG)
                if (fragment?.isVisible == true) {
                    return (fragment as TKUITripPreviewFragment).getCurrentPagerItemType()
                }
                return -1
            }

            override fun getLatestTrip(): Trip? {
                val fragment = bottomSheetFragment.getFragmentByTag(TKUITripPreviewFragment.TAG)
                if (fragment?.isVisible == true) {
                    return (fragment as TKUITripPreviewFragment).latestTrip
                }
                return null
            }

            override fun showUpdateLoader(show: Boolean, message: String) {
                if (updateModalDialog != null) {
                    updateModalDialog?.dismissAllowingStateLoss()
                    updateModalDialog = null
                }
                if (show) {
                    updateModalDialog = UpdateModalDialog.newInstance(message)
                    updateModalDialog?.show(childFragmentManager, null)
                }
            }
        }
    }

    private fun reloadTrip(tripGroup: TripGroup) {
        val fragment =
            bottomSheetFragment.getFragmentByTag(TKUITripDetailsViewControllerFragment.TAG)
        if (fragment != null && fragment is TKUITripDetailsViewControllerFragment) {
            val list = ArrayList<TripGroup>()
            list.add(tripGroup)
            fragment.updateTripGroupResult(list)
            fragment.updatePagerFragmentTripGroup(tripGroup)
        }
    }

    private fun reloadTripPreview(tripSegment: TripSegment, trip: Trip) {
        tripSegmentOnPreview = tripSegment
        val fragment = bottomSheetFragment.getFragmentByTag(TKUITripPreviewFragment.TAG)
        if (fragment?.isVisible == true) {
            val tripPreviewPagerFragment = fragment as TKUITripPreviewFragment
            tripPreviewPagerFragment.setTripSegment(tripSegment, trip.segmentList)
            tripPreviewPagerFragment.updateTripSegment(trip.segmentList)
            tripPreviewPagerFragment.updateListener(initTripPreviewPagerFragmentListener())
        }
    }

    companion object {
        fun load(
            activity: AppCompatActivity,
            containerId: Int,
            defaultLocation: LatLng? = null,
            favoriteSuggestionProvider: TKUIFavoritesSuggestionProvider? = null,
            actionButtonHandlerFactory: TKUIActionButtonHandlerFactory? = null,
            showMyLocationButtonWithoutPermission: Boolean = false,
            bottomSheetVisibilityCallback: ((Int) -> Unit)? = null,
            onBackPressOnEmptyBottomSheetCallback: ((OnBackPressedCallback) -> Unit)? = null,
        ): TKUIHomeViewControllerFragment {

            ControllerDataProvider.favoriteProvider = favoriteSuggestionProvider
            ControllerDataProvider.actionButtonHandlerFactory = actionButtonHandlerFactory

            val restored = activity.supportFragmentManager.findFragmentById(containerId) as? TKUIHomeViewControllerFragment
            val fragment = restored ?: newInstance(
                defaultLocation = defaultLocation,
                bottomSheetVisibilityCallback = bottomSheetVisibilityCallback,
                showMyLocationButtonWithoutPermission = showMyLocationButtonWithoutPermission,
                onBackPressOnEmptyBottomSheetCallback = onBackPressOnEmptyBottomSheetCallback,
            )
            fragment.bottomSheetVisibilityCallback = bottomSheetVisibilityCallback
            fragment.onBackPressOnEmptyBottomSheetCallback = onBackPressOnEmptyBottomSheetCallback
            if (restored == null) {
                activity.supportFragmentManager.beginTransaction().replace(containerId, fragment).addToBackStack(null).commit()
            }

            return fragment
        }

        /**
         * Create [TKUIHomeViewControllerFragment] instance
         *
         * @param defaultLocation to set map default location after it loads
         * @param bottomSheetVisibilityCallback Callback to detect if [TKUIHomeViewControllerFragment]
         * bottom sheet is hidden (0) or visible (1)
         * @param showMyLocationButtonWithoutPermission when true, show my location button even if
         * the foreground location permission is not yet granted and permission request will be asked
         * once the button is clicked.Will hide the button if false.
         * @param onBackPressOnEmptyBottomSheetCallback callback to be triggered when user clicked
         * back button and [TKUIHomeViewControllerFragment]'s [TKUIHomeBottomSheetFragment] is empty so the action
         * can be handled on the parent activity/fragment. Including [OnBackPressedCallback] in the callback
         * for the parent to remove([OnBackPressedCallback.remove] or not (i.e. you want to close parent activity
         * on backpress when [TKUIHomeBottomSheetFragment] is empty)
         * @return [TKUIHomeViewControllerFragment] new instance
         */
        fun newInstance(
            defaultLocation: LatLng? = null,
            bottomSheetVisibilityCallback: ((Int) -> Unit)? = null,
            showMyLocationButtonWithoutPermission: Boolean = false,
            onBackPressOnEmptyBottomSheetCallback: ((OnBackPressedCallback) -> Unit)? = null,
        ) = TKUIHomeViewControllerFragment().apply {
            arguments = Bundle().apply {
                defaultLocation?.let {
                    putDouble("tkui_lat", it.lat)
                    putDouble("tkui_lon", it.lng)
                }
                putBoolean("tkui_show_location", showMyLocationButtonWithoutPermission)
            }
            this.defaultLocation = defaultLocation
            this.bottomSheetVisibilityCallback = bottomSheetVisibilityCallback
            this.showMyLocationButtonWithoutPermission = showMyLocationButtonWithoutPermission
            this.onBackPressOnEmptyBottomSheetCallback = onBackPressOnEmptyBottomSheetCallback
        }
    }
}