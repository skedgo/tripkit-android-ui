package com.skedgo.tripkit.ui.tripresult

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewConfiguration
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.viewpager2.widget.ViewPager2
import com.google.android.gms.maps.model.LatLng
import com.skedgo.rxtry.subscribeWithErrorHandling
import com.skedgo.tripkit.ExternalActionParams
import com.skedgo.tripkit.bookingproviders.BookingResolver
import com.skedgo.tripkit.logging.ErrorLogger
import com.skedgo.tripkit.routing.TripGroup
import com.skedgo.tripkit.routing.TripSegment
import com.skedgo.tripkit.routing.getBookingSegment
import com.skedgo.tripkit.ui.ARG_SHOW_CLOSE_BUTTON
import com.skedgo.tripkit.ui.R
import com.skedgo.tripkit.ui.TripKitUI
import com.skedgo.tripkit.common.model.location.Location
import com.skedgo.tripkit.ui.booking.apiv2.BookingV2TrackingService
import com.skedgo.tripkit.ui.core.BaseTripKitFragment
import com.skedgo.tripkit.ui.core.addTo
import com.skedgo.tripkit.ui.databinding.TripSegmentListFragmentBinding
import com.skedgo.tripkit.ui.map.getGeofenceZone
import com.skedgo.tripkit.ui.model.TripKitButton
import com.skedgo.tripkit.ui.model.TripKitButtonConfigurator
import com.skedgo.tripkit.ui.tripresults.actionbutton.ActionButtonHandlerFactory
import io.reactivex.android.schedulers.AndroidSchedulers
import io.reactivex.subjects.PublishSubject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject


class TripSegmentListFragment : BaseTripKitFragment(), View.OnClickListener {
    private val RQ_VIEW_TIMETABLE = 0
    private val RQ_VIEW_ALERTS = 1

    var position = -1

    override fun onClick(p0: View?) {
//        if (mClickListener != null && p0 != null) {
//            mClickListener?.tripKitButtonClicked(p0.id, viewModel.tripGroup)
//        }
    }

    interface OnTripKitButtonClickListener {
        fun tripKitButtonClicked(id: Int, tripGroup: TripGroup)
    }

    private var mClickListener: OnTripKitButtonClickListener? = null
    fun setOnTripKitButtonClickListener(callback: OnTripKitButtonClickListener) {
        this.mClickListener = callback
    }

    fun setOnTripKitButtonClickListener(callback: (Int, TripGroup) -> Unit) {
        this.mClickListener = object : OnTripKitButtonClickListener {
            override fun tripKitButtonClicked(id: Int, tripGroup: TripGroup) {
                callback(id, tripGroup)
            }
        }
    }

    private var tripAlertChangeValidator: (() -> Boolean)? = null
    fun setTripAlertChangeValidator(validator: () -> Boolean) {
        this.tripAlertChangeValidator = validator
    }

    interface OnTripSegmentClickListener {
        fun tripSegmentClicked(tripSegment: TripSegment)
    }

    private var onTripSegmentClickListener: OnTripSegmentClickListener? = null
    fun setOnTripSegmentClickListener(callback: OnTripSegmentClickListener) {
        this.onTripSegmentClickListener = callback
    }

    fun setOnTripSegmentClickListener(callback: (TripSegment) -> Unit) {
        this.onTripSegmentClickListener = object : OnTripSegmentClickListener {
            override fun tripSegmentClicked(tripSegment: TripSegment) {
                callback(tripSegment)
            }

        }
    }

    @Inject
    lateinit var errorLogger: ErrorLogger

    @Inject
    lateinit var viewModel: TripSegmentsViewModel

    @Inject
    lateinit var bookingResolver: BookingResolver

    @Inject
    lateinit var bookingService: BookingV2TrackingService

    lateinit var binding: TripSegmentListFragmentBinding
    private var tripGroupId: String? = null
    private var tripId: Long? = null
    private var preloadedTripGroup: TripGroup? = null
    var actionButtonHandlerFactory: ActionButtonHandlerFactory? = null
    private var tripResultMapContributor: TripResultMapContributor? = null
    private var updateStream: PublishSubject<Unit>? = null
    private var queryFromLocation: Location? = null
    private var queryToLocation: Location? = null
    private var touchSlop: Int = 0

    override fun onAttach(context: Context) {
        TripKitUI.getInstance().tripDetailsComponent().inject(this)
        super.onAttach(context)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        viewModel.onCreate(savedInstanceState)
        touchSlop = ViewConfiguration.get(requireContext()).scaledTouchSlop
        
        // Restore action button handler factory early in lifecycle
        ensureActionButtonHandlerFactory(savedInstanceState)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        viewModel.onSavedInstanceState(outState)
        
        // Save action button handler factory state
        outState.putBoolean(KEY_HAD_ACTION_BUTTON_HANDLER_FACTORY, actionButtonHandlerFactory != null)
    }

    override fun onActivityCreated(savedInstanceState: Bundle?) {
        super.onActivityCreated(savedInstanceState)
//        viewModel.tripGroupObservable
//            .observeOn(AndroidSchedulers.mainThread())
//            .subscribe { tripGroup ->
//                /* FIXME: Check if this could be removed */
//                tripGroup.displayTrip?.getBookingSegment()?.booking
//                    ?.externalActions?.forEach {}
//            }.addTo(autoDisposable)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {

        binding = TripSegmentListFragmentBinding.inflate(inflater)
        binding.lifecycleOwner = viewLifecycleOwner

        binding.viewModel = viewModel
        
        // Ensure action button handler factory is available
        ensureActionButtonHandlerFactory(savedInstanceState)
        
        // Always set the action button handler factory on the ViewModel
        viewModel.setActionButtonHandlerFactory(
            actionButtonHandlerFactory,
            queryFromLocation,
            queryToLocation
        )
        val showCloseButton = arguments?.getBoolean(ARG_SHOW_CLOSE_BUTTON, false) ?: false
        viewModel.showCloseButton.value = showCloseButton
        binding.closeButton.setOnClickListener(onCloseButtonListener)

        tripGroupId?.let { id ->
            // Paint immediately from the already-parsed group when available (avoids the
            // 2-3s blank from re-reading + deserializing a many-segment group), then keep the
            // DB/realtime subscription so subsequent updates still flow in.
            preloadedTripGroup?.let { group ->
                viewModel.renderTripGroup(group, tripId ?: -1L, savedInstanceState)
            }
            viewModel.loadTripGroup(id, tripId ?: -1L, savedInstanceState)
        }

        // Reduce layout conflicts and detach issues: disable item animations on the main list
        binding.itemsView.itemAnimator = null
        binding.itemsView.setHasFixedSize(false)
        // Let inner list consume vertical scroll before the parent bottom sheet.
        binding.itemsView.isNestedScrollingEnabled = true
        // Keep actions horizontally scrollable within nested bottom-sheet/pager hierarchy.
        binding.buttonLayout.isNestedScrollingEnabled = true
        binding.buttonLayout.layoutManager =
            LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
        setupDirectionalTouchInterception(binding.itemsView, verticalPreferred = true)
        setupDirectionalTouchInterception(binding.buttonLayout, verticalPreferred = false)

        accessibilityDefaultViewManager.setDefaultViewForAccessibility(binding.duration)
        viewModel.tripAlertChangeValidator = tripAlertChangeValidator
        return binding.root
    }

    private fun setupDirectionalTouchInterception(
        recyclerView: androidx.recyclerview.widget.RecyclerView,
        verticalPreferred: Boolean
    ) {
        recyclerView.setOnTouchListener(object : View.OnTouchListener {
            var startX = 0f
            var startY = 0f
            var directionResolved = false

            override fun onTouch(v: View?, event: MotionEvent): Boolean {
                val pager = findParentViewPager(v)
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        startX = event.x
                        startY = event.y
                        directionResolved = false
                        pager?.isUserInputEnabled = true
                        recyclerView.parent?.requestDisallowInterceptTouchEvent(true)
                    }

                    MotionEvent.ACTION_MOVE -> {
                        if (!directionResolved) {
                            val dx = kotlin.math.abs(event.x - startX)
                            val dy = kotlin.math.abs(event.y - startY)
                            if (dx > touchSlop || dy > touchSlop) {
                                directionResolved = true
                                val isVertical = dy >= dx
                                val childHandles = if (verticalPreferred) isVertical else !isVertical
                                pager?.isUserInputEnabled = !isVertical
                                recyclerView.parent?.requestDisallowInterceptTouchEvent(childHandles)
                            }
                        }
                    }

                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        pager?.isUserInputEnabled = true
                        directionResolved = false
                        recyclerView.parent?.requestDisallowInterceptTouchEvent(false)
                    }
                }
                return false
            }
        })
    }

    private fun findParentViewPager(view: View?): ViewPager2? {
        var current = view?.parent
        while (current is View) {
            if (current is ViewPager2) return current
            current = current.parent
        }
        return null
    }

    override fun onStart() {
        super.onStart()
        viewModel.onStart()
        
        // Ensure action button handler factory is available
        ensureActionButtonHandlerFactory()
    }

    private var wheelchairMessage: com.google.android.material.snackbar.Snackbar? = null

    override fun onPause() {
        wheelchairMessage?.dismiss()
        wheelchairMessage = null
        super.onPause()
    }

    override fun onResume() {
        super.onResume()

        // Segment notes come from the routing response, so reformat their distance token using
        // the latest preference whenever this screen becomes active again.
        viewModel.refreshDistanceUnits()
        
        // Ensure action button handler factory is available
        ensureActionButtonHandlerFactory()
        
        viewModel.tripGroupObservable
            .map { it.displayTrip?.wheelchairAccessUnconfirmed == true }
            .distinctUntilChanged()
            .subscribeWithErrorHandling { unconfirmed ->
                wheelchairMessage?.dismiss()
                wheelchairMessage = if (unconfirmed) {
                    com.google.android.material.snackbar.Snackbar.make(
                        binding.root, R.string.trip_wheelchair_access_unconfirmed,
                        com.google.android.material.snackbar.Snackbar.LENGTH_INDEFINITE
                    ).also { it.show() }
                } else null
            }.addTo(autoDisposable)

        viewModel.ticketInfoClicked.subscribeWithErrorHandling { url ->
            val intent = Intent(Intent.ACTION_VIEW).apply {
                data = Uri.parse(url)
            }
            startActivity(intent)
        }.addTo(autoDisposable)

        viewModel.segmentClicked
            .subscribeWithErrorHandling {
                onTripSegmentClickListener?.tripSegmentClicked(it)
            }.addTo(autoDisposable)
        viewModel.externalActionClicked
            .observeOn(AndroidSchedulers.mainThread())
            .subscribeWithErrorHandling { tripSegment ->
                handleExternalBooking(tripSegment)
            }.addTo(autoDisposable)
        viewModel.alertsClicked
            .subscribeWithErrorHandling {
                var list = mutableListOf<TripSegmentAlertsItemViewModel>()
                it.forEach { alert ->
                    val vm = TripSegmentAlertsItemViewModel()
                    vm.titleText.set(alert.title())
                    vm.descriptionText.set(alert.text())
                    list.add(vm)
                }
                val dialog = TripSegmentAlertsSheet.newInstance(list)
                dialog.show(requireFragmentManager(), "alerts_sheet")
            }.addTo(autoDisposable)
        viewModel.updatedState
            .observe(viewLifecycleOwner) {
                updateStream?.onNext(Unit)
            }

        updateStream?.subscribeWithErrorHandling {
            viewModel.validateGetOffAlerts()
        }?.addTo(autoDisposable)

        viewModel.geofenceCircles.observe(viewLifecycleOwner) {
            tripResultMapContributor?.clearMapCircles()
            showGeofences(it)
        }
    }

    private fun showGeofences(geofenceCoordinateList: List<Pair<LatLng, Double>>) {
        lifecycleScope.launch(Dispatchers.IO) {
            flow {
                geofenceCoordinateList.forEach {
                    emit(
                        requireContext().getGeofenceZone(
                            it.first.latitude,
                            it.first.longitude,
                            it.second
                        )
                    )
                }
            }.flowOn(Dispatchers.Main)
                .collect { circleOption ->
                    withContext(Dispatchers.Main) {
                        tripResultMapContributor?.addCircleToMap(circleOption)
                    }
                }
        }
    }

    private fun startAndLogActivity(tripSegment: TripSegment, intent: Intent) {
        tripSegment.booking?.virtualBookingUrl ?: tripSegment.trip?.logURL?.let {
            lifecycleScope.launch { bookingService.logTrip(it) }
        }
        startActivity(intent)
    }

    private fun handleExternalBooking(tripSegment: TripSegment) {
        tripSegment.booking?.externalActions?.firstOrNull()?.let { action ->
            val externalActionParams = ExternalActionParams.builder()
                .action(action)
                .segment(tripSegment)
                .build()
            bookingResolver.performExternalActionAsync(externalActionParams)
                .observeOn(AndroidSchedulers.mainThread())
                .subscribeWithErrorHandling { bookingAction ->
                    if (bookingAction.bookingProvider() == BookingResolver.SMS) {
                        if (bookingAction.data()
                                .resolveActivity(requireActivity().packageManager) != null) {
                            startAndLogActivity(tripSegment, bookingAction.data());
                        }
                    } else {
                        startAndLogActivity(tripSegment, bookingAction.data());
                    }
                    //            if (bookingAction.bookingProvider() == BookingResolver.SMS) {
//              if (bookingAction.data().resolveActivity(fragment.getActivity().getPackageManager()) != null) {
//                fragment.startActivity(bookingAction.data());
//
//                // This is when booking with SMS.
//                // Record the event for Analytics due to
//                // requirement of https://redmine.buzzhives.com/issues/6030.
//
//                /* FIXME: Use EventTracker to track this event.
//                BaseApp.component().tracker().send(
//                    new HitBuilders.EventBuilder()
//                        .setCategory("goalFlow")
//                        .setAction("BookSMS")
//                        .setLabel("start")
//                        .build()); */
//              }
//            } else {
//              fragment.startActivity(bookingAction.data());
//            }

                }
        }
    }

    override fun onStop() {
        super.onStop()
        viewModel!!.onStop()
    }

    //  @Subscribe
    //  public void onEvent(SegmentInfoWindowClickEvent event) {
    //    final int position = viewModel.findSegmentPosition(event.getSegment());
    //    if (position != -1) {
    //      if (itemsView != null) {
    //        itemsView.smoothScrollToPosition(position);
    //      }
    //    }
    //  }
    //
    //  @Subscribe
    //  public void onEvent(ViewTimetableButtonClickEvent event) {
    //    // Show the Timetable screen
    //    startActivityForResult(ViewTimetableActivity.newIntent(
    //        getActivity(),
    //        event.scheduledSegment
    //    ), RQ_VIEW_TIMETABLE);
    //  }
    //
    //  @Subscribe
    //  public void onEvent(ShowAlertsEvent event) {
    //    startActivityForResult(ViewAlertsActivity.newIntent(
    //        getActivity(), new ArrayList<>(event.getAlerts())
    //    ), RQ_VIEW_ALERTS);
    //  }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode == Activity.RESULT_OK) {
            //      if (requestCode == RQ_VIEW_ALERTS) {
            //        final RealtimeAlert selectedAlert = data.getParcelableExtra(ViewAlertsActivity.KEY_SELECTED_ALERT);
            //        final View view = getView();
            //        if (view != null) {
            //          // A trick to avoid event loss.
            //          // This ensures the listening view controllers can receive
            //          // the event after onResume() which is the point of bus registration.
            //          view.post(() -> bus.post(new AlertClickEvent(selectedAlert)));
            //        }
            //      } else if (requestCode == RQ_AUTH) {
            //        if (data != null) {
            //          BookingForm form = data.getParcelableExtra(KEY_FORM);
            //          if (form != null) {
            //            viewModel.updateBookingForm(form);
            //          } else {
            //            viewModel.updateBookingForm();
            //          }
            //        }
        } else if (requestCode == RQ_VIEW_TIMETABLE) {
            //        final TimetableEntry selectedService = data.getParcelableExtra(SegmentTimetableFragment.KEY_SELECTED_SERVICE);
            //        final long segmentId = data.getLongExtra(SegmentTimetableFragment.KEY_SEGMENT_ID, -1);
            //        viewModel.onAlternativeTimeForTripSegmentSelected(segmentId, selectedService)
            //            .observeOn(AndroidSchedulers.mainThread())
            //            .compose(bindToLifecycle().forCompletable())
            //            .subscribe(() -> {
            //            }, (error -> {
            //              Toast.makeText(getContext(), R.string.an_unexpected_network_error_has_occurred_dot_please_retry_dot, Toast.LENGTH_LONG).show();
            //              errorLogger.trackError(error);
            //            }));
            //      }
        }

        //    if (requestCode == RQ_UBER_SSO) {
        //      LoginManager loginManager = getLoginManager();
        //      loginManager.onActivityResult(getActivity(), requestCode, resultCode, data);
        //    }
    }

    //  @NonNull
    //  private LoginManager getLoginManager() {
    //    final Context context = BaseApp.component().appContext();
    //    AccessTokenManager accessTokenManager = new AccessTokenManager(context);
    //    return new LoginManager(accessTokenManager, new LoginCallback() {
    //      @Override public void onLoginCancel() {}
    //
    //      @Override public void onLoginError(@NonNull AuthenticationError error) {
    //        Toast.makeText(context, error.name(), Toast.LENGTH_SHORT).show();
    //      }
    //
    //      @Override public void onLoginSuccess(@NonNull AccessToken accessToken) {
    //        viewModel.handleLoginSuccess(accessToken)
    //            .doOnError(errorLogger::trackError)
    //            .filter(bookingForm -> bookingForm != null)
    //            .subscribe(bookingForm -> {
    //              if (bookingForm.externalAction() != null) {
    //                Intent intent = ExternalProviderAuthActivity.newIntent(getActivity(), bookingForm);
    //                startActivityForResult(intent, RQ_AUTH);
    //              } else {
    //                viewModel.updateBookingForm(bookingForm);
    //              }
    //            }, error -> {
    //              Toast.makeText(context, R.string.there_was_an_error_and_it_was_reported_to_us_dot_please_try_again, Toast.LENGTH_SHORT).show();
    //            });
    //      }
    //
    //      @Override public void onAuthorizationCodeReceived(@NonNull String authorizationCode) {}
    //    }, UberSsoHandler.Companion.createUberSessionConfig(context), RQ_UBER_SSO);
    //  }

    //  private void requestAlternativeTimes() {
    //    getFragmentManager().beginTransaction().add(
    //        AlternativeTripsFragment
    //            .newInstance(viewModel.getTripGroup().uuid()), null)
    //        .commitAllowingStateLoss();
    //  }
    //
    //  private void showQRCode(BookingConfirmation confirmation) {
    //    startActivity(QrCodeViewerActivity.newIntent(
    //        getActivity(),
    //        confirmation,
    //        viewModel.getTimeZoneId()
    //    ));
    //  }

    private fun showMessage(info: String) {
        val builder = AlertDialog.Builder(requireActivity())
            .setMessage(info)
            .setPositiveButton(R.string.ok) { dialog, which -> dialog.dismiss() }
        builder.show()
    }

    private fun restoreActionButtonHandlerFactory() {
        // Try to get the factory from the application context using reflection
        try {
            val application = requireActivity().application
            val applicationClass = application.javaClass
            
            // Try to find the actionButtonHandlerFactory field
            val factoryField = applicationClass.declaredFields.find { 
                it.name == "actionButtonHandlerFactory" && 
                it.type.name.contains("ActionButtonHandlerFactory")
            }
            
            if (factoryField != null) {
                factoryField.isAccessible = true
                val restoredFactory = factoryField.get(application) as? ActionButtonHandlerFactory
                if (restoredFactory != null) {
                    actionButtonHandlerFactory = restoredFactory
                }
            }
        } catch (e: Exception) {
            // Factory restoration failed, continue without it
        }
    }
    
    private fun ensureActionButtonHandlerFactory(savedInstanceState: Bundle?) {
        // Restore factory if we don't have one and we should have had one
        if (actionButtonHandlerFactory == null && savedInstanceState?.getBoolean(KEY_HAD_ACTION_BUTTON_HANDLER_FACTORY, false) == true) {
            restoreActionButtonHandlerFactory()
            
            // After restoration, ensure the ViewModel is updated with the restored factory
            if (actionButtonHandlerFactory != null) {
                viewModel.setActionButtonHandlerFactory(
                    actionButtonHandlerFactory,
                    queryFromLocation,
                    queryToLocation
                )
            }
        }
    }
    
    private fun ensureActionButtonHandlerFactory() {
        // Try to restore factory if we don't have one (for cases where savedInstanceState is null)
        if (actionButtonHandlerFactory == null) {
            restoreActionButtonHandlerFactory()
            
            // After restoration, ensure the ViewModel is updated with the restored factory
            if (actionButtonHandlerFactory != null) {
                viewModel.setActionButtonHandlerFactory(
                    actionButtonHandlerFactory,
                    queryFromLocation,
                    queryToLocation
                )
            }
        }
    }

    companion object {
        // Action button handler factory state key
        private const val KEY_HAD_ACTION_BUTTON_HANDLER_FACTORY = "had_action_button_handler_factory"
    }

    class Builder {
        private var tripGroupId: String? = null
        private var tripId: Long? = null
        private var preloadedTripGroup: TripGroup? = null
        private var buttons: List<TripKitButton>? = null
        private var buttonConfigurator: TripKitButtonConfigurator? = null
        private var showCloseButton = false
        private var actionButtonHandlerFactory: ActionButtonHandlerFactory? = null
        private var tripResultMapContributor: TripResultMapContributor? = null
        private var updateStream: PublishSubject<Unit>? = null
        private var queryFromLocation: Location? = null
        private var queryToLocation: Location? = null

        fun withTripGroupId(tripGroupId: String): Builder {
            this.tripGroupId = tripGroupId
            return this
        }

        fun withTripId(tripId: Long?): Builder {
            tripId?.let {
                this.tripId = it
            }
            return this
        }

        fun withTripGroup(tripGroup: TripGroup?): Builder {
            this.preloadedTripGroup = tripGroup
            return this
        }

        fun withActionButtonHandlerFactory(factory: ActionButtonHandlerFactory?): Builder {
            this.actionButtonHandlerFactory = factory
            return this
        }

        fun withMapContributor(contributor: TripResultMapContributor): Builder {
            this.tripResultMapContributor = contributor
            return this
        }


        fun showCloseButton(showCloseButton: Boolean): Builder {
            this.showCloseButton = showCloseButton
            return this
        }

        fun withUpdateStream(updateStream: PublishSubject<Unit>): Builder {
            this.updateStream = updateStream
            return this
        }

        fun withQueryLocations(from: Location?, to: Location?): Builder {
            this.queryFromLocation = from
            this.queryToLocation = to
            return this
        }

        fun build(): TripSegmentListFragment {
            assert(tripGroupId != null)

            val args = Bundle()
            args.putBoolean(ARG_SHOW_CLOSE_BUTTON, showCloseButton)

            // Initialize fragment
            val fragment = TripSegmentListFragment()
            fragment.arguments = args
            fragment.tripGroupId = tripGroupId
            fragment.tripId = tripId ?: -1
            fragment.preloadedTripGroup = preloadedTripGroup
            fragment.actionButtonHandlerFactory = actionButtonHandlerFactory
            fragment.tripResultMapContributor = tripResultMapContributor
            fragment.updateStream = updateStream
            fragment.queryFromLocation = queryFromLocation
            fragment.queryToLocation = queryToLocation
            return fragment

        }
    }
}
