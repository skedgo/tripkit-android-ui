package com.skedgo.tripkit.ui.timetables

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.InflateException
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.TextView
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewModelScope
import androidx.core.content.ContextCompat
import com.skedgo.rxtry.subscribeWithErrorHandling
import com.skedgo.tripkit.common.model.TransportMode
import com.skedgo.tripkit.common.model.stop.ScheduledStop
import com.skedgo.tripkit.common.util.TimeUtils
import com.skedgo.tripkit.routing.SegmentType
import com.skedgo.tripkit.routing.TripSegment
import com.skedgo.tripkit.ui.BuildConfig
import com.skedgo.tripkit.ui.R
import com.skedgo.tripkit.ui.TripKitUI
import com.skedgo.tripkit.ui.compose.TripKitUITheme
import com.skedgo.tripkit.ui.core.BaseTripKitPagerFragment
import com.skedgo.tripkit.ui.core.OnResultStateListener
import com.skedgo.tripkit.ui.core.addTo
import com.skedgo.tripkit.ui.databinding.TimetableFragmentBinding
import com.skedgo.tripkit.ui.dialog.TimeDatePickerFragment
import com.skedgo.tripkit.ui.model.TimetableEntry
import com.skedgo.tripkit.ui.model.TripKitButton
import com.skedgo.tripkit.ui.search.ARG_SHOW_SEARCH_FIELD
import com.skedgo.tripkit.ui.tripresult.ActionButtonClickListener
import com.skedgo.tripkit.ui.tripresult.ActionButtonViewModel
import com.skedgo.tripkit.ui.tripresult.TripSegmentActionButton
import com.skedgo.tripkit.ui.tripresults.GetTransportIconTintStrategy
import com.skedgo.tripkit.ui.tripresults.actionbutton.ActionButton
import com.skedgo.tripkit.ui.tripresults.actionbutton.ActionButtonHandler
import com.skedgo.tripkit.ui.utils.createSummaryIcon
import com.skedgo.tripkit.ui.utils.getSegmentIconObservable
import com.skedgo.tripkit.ui.utils.observe
import com.skedgo.tripkit.ui.views.MultiStateView
import io.reactivex.Observable
import io.reactivex.android.schedulers.AndroidSchedulers
import io.reactivex.schedulers.Schedulers
import io.reactivex.subjects.BehaviorSubject
import io.reactivex.subjects.PublishSubject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.util.concurrent.TimeUnit
import javax.inject.Inject

private const val STATE_TIMETABLE_QUERY = "timetableQuery"
private const val STATE_TIMETABLE_OPENED = "timetableOpened"

class TimetableFragment : BaseTripKitPagerFragment(), View.OnClickListener {

    /**
     * This callback will be invoked when a specific timetable entry is clicked.
     */
    interface OnTimetableEntrySelectedListener {
        fun onTimetableEntrySelected(
            segment: TripSegment?,
            service: TimetableEntry,
            stop: ScheduledStop,
            minStartTime: Long
        )
    }

    private var timetableEntrySelectedListener: MutableList<OnTimetableEntrySelectedListener> =
        mutableListOf()

    fun addOnTimetableEntrySelectedListener(callback: OnTimetableEntrySelectedListener) {
        if (!timetableEntrySelectedListener.contains(callback)) {
            timetableEntrySelectedListener.add(callback)
        }
    }

    fun addOnTimetableEntrySelectedListener(listener: (TimetableEntry, ScheduledStop, Long) -> Unit) {
        this.timetableEntrySelectedListener.add(object : OnTimetableEntrySelectedListener {
            override fun onTimetableEntrySelected(
                segment: TripSegment?,
                service: TimetableEntry,
                stop: ScheduledStop,
                minStartTime: Long
            ) {
                listener(service, stop, minStartTime)
            }
        })
    }


    /**
    When you provide the Timetable fragment with buttons, this callback will be called when one is clicked.
     */
    interface OnTripKitButtonClickListener {
        fun onTripButtonClicked(id: Int, stop: ScheduledStop)
    }

    private var tripButtonClickListener: OnTripKitButtonClickListener? = null
    fun setOnTripKitButtonClickListener(listener: OnTripKitButtonClickListener) {
        this.tripButtonClickListener = listener
    }

    fun setOnTripKitButtonClickListener(listener: (Int, ScheduledStop) -> Unit) {
        this.tripButtonClickListener = object : OnTripKitButtonClickListener {
            override fun onTripButtonClicked(id: Int, stop: ScheduledStop) {
                listener(id, stop)
            }
        }
    }

    var segmentActionStream: PublishSubject<TripSegment>? = null

    private val viewModel: TimetableViewModel by viewModels() { viewModelFactory }

    @Inject
    lateinit var viewModelFactory: TimetableViewModelFactory

    var stop: ScheduledStop? = null
        set(value) {
            if (value != null) {
                this.viewModel.stop.accept(value);
            }
            field = value
        }

    var tripSegment: TripSegment? = null
        set(value) {
            if (value != null) {
                this.viewModel.serviceTripId.accept(value.serviceTripId)
            } else {
                this.viewModel.serviceTripId.accept("")
            }
            field = value
        }

    var _tripSegment: TripSegment? = null

    var cachedStop: ScheduledStop? = null
    var cachedShowSearchBar: Boolean = true
    var fromPreview: Boolean = false
    var showTitleIconInHeader: Boolean = false
    var cachedBookingActions: ArrayList<String>? = null

    var bookingActions: ArrayList<String>? = null
        set(value) {
            if (value != null) {
                this.viewModel.withBookingActions(value, tripSegment)
            }
            field = value
        }
    // Keep the latest input even when ON_PAUSE disposes a pending debounce.
    private val filterThrottle = BehaviorSubject.createDefault("")
    private lateinit var binding: TimetableFragmentBinding
    protected var buttons: List<TripKitButton> = emptyList()
    var servicesAreLoaded = false
    private val isStopTimetable get() = tripSegment == null && !fromPreview
    private var pendingInitialNowScroll by mutableStateOf(false)
    private var servicesForCompose by mutableStateOf<List<ServiceViewModel>>(emptyList())
    private var servicesLazyListState: LazyListState? = null
    private var lastLoadRequestSize = -1
    private val composeButtons = mutableMapOf<String, ComposeButtonState>()
    private var actionButtonTemplateProvider: ActionButtonTemplateProvider? = null

    override fun onAttach(context: Context) {
        TripKitUI.getInstance().inject(this);
        super.onAttach(context)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)

        outState.putParcelable(ARG_STOP, stop)
        outState.putStringArrayList(ARG_BOOKING_ACTION, bookingActions)
        outState.putBoolean(ARG_SHOW_SEARCH_FIELD, viewModel.showSearch.value ?: false)
        outState.putBoolean(ARG_SHOW_CLOSE_BUTTON, viewModel.showCloseButton.value ?: false)
        outState.putString(STATE_TIMETABLE_QUERY, filterThrottle.value.orEmpty())
        if (isStopTimetable) outState.putBoolean(STATE_TIMETABLE_OPENED, servicesAreLoaded)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        savedInstanceState?.let { arguments = it }
        filterThrottle.onNext(savedInstanceState?.getString(STATE_TIMETABLE_QUERY).orEmpty())
        servicesAreLoaded = savedInstanceState?.getBoolean(STATE_TIMETABLE_OPENED) == true

        bookingActions = cachedBookingActions ?: arguments?.getStringArrayList(ARG_BOOKING_ACTION)
    }

    override fun onResume() {
        super.onResume()

        // Restore the filter before resuming rows, rather than showing unfiltered
        // departures for another debounce interval beneath a restored query.
        viewModel.filter.accept(filterThrottle.value.orEmpty())
        viewModel.startRealtime()
        setObservers()

        if (stop == null) {
            stop = cachedStop
        }

        tripSegment = _tripSegment
    }

    internal fun applyTimetableState(msv: MultiStateView, state: MultiStateView.ViewState) {
        if (state == MultiStateView.ViewState.EMPTY) {
            if (
                activity is OnResultStateListener &&
                (activity as OnResultStateListener).provideEmptyView() != null
            ) {
                msv.setViewForState(
                    (activity as OnResultStateListener).provideEmptyView()!!,
                    MultiStateView.ViewState.EMPTY,
                    true
                )
            } else {
                val emptyView =
                    LayoutInflater.from(activity).inflate(R.layout.generic_empty_view, null)
                msv.setViewForState(emptyView, MultiStateView.ViewState.EMPTY, true)
            }
        } else {
            msv.viewState = state
        }
    }

    // TODO code moved from [onResume], breakdown result handling into specific functions
    private fun setObservers() {
        filterThrottle
            .debounce(500, TimeUnit.MILLISECONDS)
            .observeOn(AndroidSchedulers.mainThread())
            .subscribeWithErrorHandling {
                viewModel.filter.accept(it)
            }.addTo(autoDisposable)

        viewModel.onError.observeOn(AndroidSchedulers.mainThread()).subscribeWithErrorHandling { error ->
            binding.multiStateView.let { msv ->
                if (activity is OnResultStateListener) {
                    msv.setViewForState(
                        (activity as OnResultStateListener).provideErrorView(error),
                        MultiStateView.ViewState.ERROR, true
                    )
                } else {
                    val errorView =
                        LayoutInflater.from(activity).inflate(R.layout.generic_error_view, null)
                    errorView?.findViewById<TextView>(R.id.errorMessageView)?.text = error
                    msv.setViewForState(errorView, MultiStateView.ViewState.ERROR, true)
                }
            }
        }.addTo(autoDisposable)

        viewModel.stateChange.observeOn(AndroidSchedulers.mainThread()).subscribeWithErrorHandling {
            applyTimetableState(binding.multiStateView, it)
        }.addTo(autoDisposable)

        viewModel.scrollToNow
            .delay(
                500,
                TimeUnit.MILLISECONDS
            ) // 500 ms is a guess, wait for the data to be set to the adapter.
            .observeOn(AndroidSchedulers.mainThread())
            .subscribeWithErrorHandling {
                scrollToNowPosition()
            }.addTo(autoDisposable)

        if (isStopTimetable) {
            viewModel.initialNowScroll
                .subscribeWithErrorHandling { pendingInitialNowScroll = true }
                .addTo(autoDisposable)
            viewModel.openNow(scroll = !servicesAreLoaded)
            servicesAreLoaded = true
        } else {
            val buffer = if (tripSegment == null) {
                TimeUtils.InMillis.MINUTE * 10
            } else {
                (60 * 20)
            }
            viewModel.downloadTimetable.accept(
                (tripSegment?.startTimeInSecs
                    ?: System.currentTimeMillis()) - buffer
            )
        }

        viewModel.actionChosen.observeOn(AndroidSchedulers.mainThread())
            .subscribeWithErrorHandling {
                if (viewModel.action == "book") {
                    viewModel.buttonText.value = "Booking..."
                    viewModel.enableButton.value = false
                }
                tripPreviewPagerListener?.onServiceActionButtonClicked(
                    tripSegment,
                    viewModel.action
                )
            }.addTo(autoDisposable)

        viewModel.timetableEntryChosen.observeOn(AndroidSchedulers.mainThread()).subscribeWithErrorHandling {
            if (viewModel.action.isNotEmpty() || fromPreview) {
                tripSegment?.let { segmentActionStream?.onNext(it) }
                if (BuildConfig.TRIPKIT_UI_VERSION < 2) {
                    // FIXME processing data, e.g. getting waypoints and updated data, showing dialog updating should be moved on this class' ViewModel
                    //  and only have the listener trigger the additional actions from the class using TimetableFragment for the result.
                    //  More importantly, viewModelScope instance should not be passed and used outside its ViewModel
                    tripPreviewPagerListener?.onTimetableEntryClicked(
                        tripSegment,
                        viewModel.viewModelScope,
                        it
                    )
                } else {
                    viewModel.onTimetableEntryClicked(it, tripSegment)
                }
            } else {
                Observable.combineLatest(
                    viewModel.stopRelay,
                    viewModel.startTimeRelay
                ) { one: ScheduledStop, two: Long -> one to two }
                    .take(1).subscribeWithErrorHandling { pair ->
                        timetableEntrySelectedListener.forEach { listener ->
                            listener.onTimetableEntrySelected(
                                tripSegment,
                                it,
                                pair.first,
                                pair.second
                            )
                        }
                    }.addTo(autoDisposable)
            }
        }.addTo(autoDisposable)

        observe(viewModel.showTimeTableEntry) {
            it?.let {
                tripPreviewPagerListener?.viewTimetableEntry(
                    it.tripGroup,
                    it.trip,
                    it.tripSegment
                )
            }
        }

        observe(viewModel.showUpdateLoader) {
            it?.let {
                tripPreviewPagerListener
                    ?.showUpdateLoader(it, getString(R.string.str_updating))
            }
        }

        // Observer for services list changes
        viewModel.servicesObservable
            .observeOn(AndroidSchedulers.mainThread())
            .subscribeWithErrorHandling { servicesList ->
                servicesForCompose = servicesList
                if (!isStopTimetable && !servicesAreLoaded) {
                    scrollToNowPosition()
                    servicesAreLoaded = true
                }
            }.addTo(autoDisposable)
    }

    fun setBookingActions(bookingActions: List<String>?) {
        viewModel.enableButton.value = true
        if (!bookingActions.isNullOrEmpty()) {
            val list = ArrayList<String>()
            list.addAll(bookingActions.toMutableList())
            arguments?.putStringArrayList(ARG_BOOKING_ACTION, list)
            try {
                this.bookingActions = list
            } catch (e: Exception) {
                Timber.e(e)
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        binding = TimetableFragmentBinding.inflate(layoutInflater)
        binding.lifecycleOwner = viewLifecycleOwner

        binding.viewModel = viewModel
        setupServiceNumberChipsCompose()
        setupSearchSetTimeCompose()
        setupServicesListCompose()

        composeButtons.clear()
        binding.buttonLayout.removeAllViews()
        buttons.forEach { addButtonView(it) }

        return binding.root
    }

    private fun setupSearchSetTimeCompose() {
        binding.departuresSearchSetTimeCompose.setViewCompositionStrategy(
            ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed
        )
        binding.departuresSearchSetTimeCompose.setContent {
            TripKitUITheme {
                TimetableSearchSetTimeCompose(
                    initialSearchText = filterThrottle.value.orEmpty(),
                    onSearchTextChanged = { searchText ->
                        filterThrottle.onNext(searchText)
                    },
                    onTimeClick = ::selectTime
                )
            }
        }
    }

    private fun setupServiceNumberChipsCompose() {
        binding.serviceLineRecyclerView.setViewCompositionStrategy(
            ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed
        )
        binding.serviceLineRecyclerView.setContent {
            TripKitUITheme {
                val chips by viewModel.serviceNumbers.observeAsState(emptyList())
                TimetableServiceNumberChips(items = chips)
            }
        }
    }

    private fun setupServicesListCompose() {
        binding.composeServicesList.setViewCompositionStrategy(
            ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed
        )
        binding.composeServicesList.setContent {
            TripKitUITheme {
                val lazyListState = rememberLazyListState()
                DisposableEffect(lazyListState) {
                    servicesLazyListState = lazyListState
                    onDispose {
                        if (servicesLazyListState === lazyListState) {
                            servicesLazyListState = null
                        }
                    }
                }
                if (isStopTimetable) {
                    LaunchedEffect(lazyListState) {
                        lazyListState.interactionSource.interactions.collect { interaction ->
                            if (interaction is DragInteraction.Start) cancelInitialNowScroll()
                        }
                    }
                    LaunchedEffect(lazyListState, pendingInitialNowScroll) {
                        if (!pendingInitialNowScroll) return@LaunchedEffect
                        snapshotFlow { lazyListState.layoutInfo.totalItemsCount }.first { it > 0 }
                        if (!lazyListState.isScrollInProgress) {
                            val position = viewModel.getStopNowPosition()
                            if (position in servicesForCompose.indices) lazyListState.scrollToItem(position)
                        }
                        pendingInitialNowScroll = false
                    }
                }
                TimetableServicesListCompose(
                    services = servicesForCompose,
                    listState = lazyListState,
                    onVisibleRangeChanged = { firstVisible, lastVisible ->
                        val nowPosition = viewModel.getFirstNowPosition()
                        binding.goToNowButton.visibility =
                            if (nowPosition in firstVisible..lastVisible) View.GONE else View.VISIBLE
                    },
                    onReachedEnd = {
                        if (viewModel.showLoading.value == true || servicesForCompose.isEmpty()) return@TimetableServicesListCompose
                        if (lastLoadRequestSize != servicesForCompose.size) {
                            lastLoadRequestSize = servicesForCompose.size
                            viewModel.downloadMoreTimetableAsync()
                        }
                    },
                    fromPreview = fromPreview
                )
            }
        }
    }

    fun replaceButton(id: String, newLayoutId: Int) {
        buttons.forEach { button ->
            if (button.id == id) {
                composeButtons[id]?.let { composeState ->
                    val updatedButton = TripKitButton(button.id, newLayoutId)
                    val updatedState = buildComposeState(updatedButton) ?: return@let
                    if (composeState.actionTag != updatedState.actionTag) return@let

                    composeState.viewModel.update(
                        requireContext(),
                        resolveActionButton(updatedState.actionState)
                    )
                    button.layoutResourceId = newLayoutId
                    return@forEach
                }
                composeButtons.remove(id)

                val currentView = binding.buttonLayout.findViewWithTag<View?>(id)
                currentView?.let {
                    val currentViewIndex = binding.buttonLayout.indexOfChild(currentView)
                    val newView = layoutInflater.inflate(newLayoutId, null, false)
                    newView.tag = button.id
                    newView.setOnClickListener(this)

                    binding.buttonLayout.removeView(currentView)
                    binding.buttonLayout.addView(newView, currentViewIndex)
                    button.layoutResourceId = newLayoutId
                }
            }
        }
    }

    override fun onActivityCreated(savedInstanceState: Bundle?) {
        super.onActivityCreated(savedInstanceState)
        activity?.let {
            val imm = it.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.hideSoftInputFromWindow(view?.windowToken, 0);
        }

        viewModel.setText(requireContext())
        arguments?.let {
            handleArguments(it)
        }
    }

    private fun handleArguments(it: Bundle) {
    }


    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        stop = arguments?.getParcelable(ARG_STOP)
        if (stop == null) {
            stop = cachedStop
        }
        tripSegment = _tripSegment
        updateTitleIcon()

        binding.goToNowButton.setOnClickListener {
            if (isStopTimetable) cancelInitialNowScroll()
            scrollToNowPosition()
        }

        bookingActions =
            cachedBookingActions ?: savedInstanceState?.getStringArrayList(ARG_BOOKING_ACTION)
                ?: arguments?.getStringArrayList(ARG_BOOKING_ACTION)

        val showCloseButton = arguments?.getBoolean(ARG_SHOW_CLOSE_BUTTON, false) ?: false
        viewModel.showCloseButton.value = showCloseButton

        val showSearchBar = arguments?.getBoolean(ARG_SHOW_SEARCH_FIELD) ?: cachedShowSearchBar
        viewModel.showSearch.value = showSearchBar

        binding.closeButton.setOnClickListener(onCloseButtonListener)

        segmentActionStream?.let {
            it.subscribeOn(Schedulers.io())
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe({
                    setBookingActions(it.booking?.externalActions)
                }, { it.printStackTrace() })
                .addTo(autoDisposable)
        }
    }

    private fun updateTitleIcon() {
        if (!showTitleIconInHeader) {
            binding.titleIcon.visibility = View.GONE
            return
        }

        val segment = tripSegment
        if (segment == null) {
            binding.titleIcon.visibility = View.GONE
            return
        }

        val canUseHeaderPipeline = segment.modeInfo?.localIconName != null && segment.darkVehicleIcon != 0
        if (!canUseHeaderPipeline) {
            val fallback = getLegacyFallbackIcon(segment)
            binding.titleIcon.setImageDrawable(fallback)
            binding.titleIcon.visibility = if (fallback != null) View.VISIBLE else View.GONE
            return
        }

        segment.getSegmentIconObservable(
            requireContext(),
            GetTransportIconTintStrategy(resources)
        ).map { drawable ->
            drawable?.let { segment.createSummaryIcon(requireContext(), it) }
        }.observeOn(AndroidSchedulers.mainThread())
            .subscribe({ summaryIcon ->
                val finalIcon = summaryIcon ?: getLegacyFallbackIcon(segment)
                binding.titleIcon.setImageDrawable(finalIcon)
                binding.titleIcon.visibility = if (finalIcon != null) View.VISIBLE else View.GONE
            }, {
                val fallback = getLegacyFallbackIcon(segment)
                binding.titleIcon.setImageDrawable(fallback)
                binding.titleIcon.visibility = if (fallback != null) View.VISIBLE else View.GONE
            }).addTo(autoDisposable)
    }

    private fun getLegacyFallbackIcon(segment: TripSegment): android.graphics.drawable.Drawable? {
        val localIconResId = TransportMode.getLocalIconResId(segment.transportModeId)
        return when {
            segment.getType() == SegmentType.ARRIVAL || segment.getType() == SegmentType.DEPARTURE ->
                ContextCompat.getDrawable(requireContext(), R.drawable.v4_ic_map_location)
            localIconResId != 0 ->
                ContextCompat.getDrawable(requireContext(), localIconResId)
            segment.action?.contains("<TIME>: Wait") == true ->
                ContextCompat.getDrawable(requireContext(), R.drawable.ic_wait)
            else -> null
        }
    }

    private fun cancelInitialNowScroll() {
        viewModel.cancelInitialNowScroll()
        pendingInitialNowScroll = false
    }

    private fun scrollToNowPosition(loadDelay: Long = 0) {
        lifecycleScope.launch {
            delay(loadDelay)
            withContext(Dispatchers.Main) {
                val listState = servicesLazyListState ?: return@withContext
                val firstNowPosition = viewModel.getFirstNowPosition()
                val itemCount = servicesForCompose.size

                if (firstNowPosition in 0 until itemCount) {
                    listState.scrollToItem(firstNowPosition)
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        viewModel.stopRealtime()
    }

    override fun onDestroyView() {
        super.onDestroyView()
    }

    private fun removeViewLsiteners() {
        // No-op: service list is Compose-based.
    }

    fun clearInstances() {
        timetableEntrySelectedListener.clear()
        tripButtonClickListener = null
        segmentActionStream = null
        stop = null
        tripSegment = null
        _tripSegment = null
        cachedStop = null
        cachedBookingActions = null
        bookingActions = null
    }

    override fun onDestroy() {
        super.onDestroy()
        viewModel.onCleared()
    }

    fun selectTime() {
        val fragment = TimeDatePickerFragment.newInstance(getString(R.string.set_time))
        fragment.timeRelay
            .skip(1)
            .subscribeWithErrorHandling {
                if (isStopTimetable) cancelInitialNowScroll()
                viewModel.services.update(listOf())
                viewModel.onDateChanged.accept(it)
            }.addTo(autoDisposable)
        fragment.show(childFragmentManager, null)
    }

    override fun onClick(p0: View?) {
        if (p0 != null) {
            tripButtonClickListener?.onTripButtonClicked(p0.id, viewModel.stop.value!!)
        }
    }

    private fun addButtonView(button: TripKitButton) {
        if (button.id == ActionButtonHandler.ACTION_TAG_SHARE && getString(R.string.share_url).isBlank()) return
        val composeState = buildComposeState(button)
        if (composeState != null) {
            val composeView = ComposeView(requireContext()).apply {
                tag = button.id
                id = composeState.viewId
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
                setContent {
                    TripSegmentActionButton(
                        viewModel = composeState.viewModel,
                        listener = composeState.clickListener
                    )
                }
            }
            composeButtons[button.id] = composeState
            binding.buttonLayout.addView(composeView)
            return
        }

        try {
            val inflatedButton = layoutInflater.inflate(button.layoutResourceId, null, false)
            inflatedButton.tag = button.id
            inflatedButton.setOnClickListener(this)
            binding.buttonLayout.addView(inflatedButton)
        } catch (e: InflateException) {
            Timber.e("Invalid button layout ${button.layoutResourceId}", e)
        }
    }

    private fun buildComposeState(button: TripKitButton): ComposeButtonState? {
        val entryName = runCatching {
            resources.getResourceEntryName(button.layoutResourceId)
        }.getOrNull()

        val actionTag = button.id

        val actionState = ComposeActionState(
            actionTag = actionTag,
            favoriteSelected = actionTag == ActionButtonHandler.ACTION_TAG_FAVORITE &&
                entryName == "favorite_remove_button"
        )
        val viewModel = ActionButtonViewModel(requireContext(), resolveActionButton(actionState))
        val viewId = when (actionTag) {
            ActionButtonHandler.ACTION_TAG_FAVORITE -> R.id.favoriteButton
            ActionButtonHandler.ACTION_TAG_SHARE -> R.id.shareButton
            else -> R.id.goButton
        }
        val listener = object : ActionButtonClickListener {
            override fun onItemClick(
                tag: String,
                actionButtonViewModel: ActionButtonViewModel,
                context: Context
            ) {
                this@TimetableFragment.viewModel.stop.value?.let { stop ->
                    tripButtonClickListener?.onTripButtonClicked(viewId, stop)
                }
            }
        }
        return ComposeButtonState(
            actionTag = actionTag,
            actionState = actionState,
            viewModel = viewModel,
            viewId = viewId,
            clickListener = listener
        )
    }

    private fun resolveActionButton(actionState: ComposeActionState): ActionButton {
        val tag = actionState.actionTag
        return actionButtonTemplateProvider
            ?.getActionButton(requireContext(), tag, actionState.favoriteSelected)
            ?: actionState.toActionButton(requireContext())
    }

    private data class ComposeActionState(
        val actionTag: String,
        val favoriteSelected: Boolean = false
    ) {
        fun toActionButton(context: Context): ActionButton {
            return when (actionTag) {
                ActionButtonHandler.ACTION_TAG_FAVORITE -> ActionButton(
                    text = if (favoriteSelected) {
                        context.getString(R.string.remove_favourite)
                    } else {
                        context.getString(R.string.favourite)
                    },
                    tag = ActionButtonHandler.ACTION_TAG_FAVORITE,
                    icon = R.drawable.ic_favorite,
                    isPrimary = false
                )

                ActionButtonHandler.ACTION_TAG_SHARE -> ActionButton(
                    text = context.getString(R.string.share_arrival),
                    tag = ActionButtonHandler.ACTION_TAG_SHARE,
                    icon = R.drawable.ic_share,
                    isPrimary = false
                )

                else -> ActionButton(
                    text = context.getString(R.string.go),
                    tag = ActionButtonHandler.ACTION_TAG_GO_NOT_PRIMARY,
                    icon = R.drawable.ic_directions,
                    isPrimary = false
                )
            }
        }
    }

    private data class ComposeButtonState(
        val actionTag: String,
        val actionState: ComposeActionState,
        val viewModel: ActionButtonViewModel,
        val viewId: Int,
        val clickListener: ActionButtonClickListener
    )

    fun interface ActionButtonTemplateProvider {
        fun getActionButton(context: Context, tag: String, selected: Boolean): ActionButton?
    }


    fun showShareDialog() {
        val shareUrl = getString(R.string.share_url)
        if (shareUrl.isBlank()) return
        val scheduledStop = stop ?: return
        val visibleItems = servicesLazyListState?.layoutInfo?.visibleItemsInfo.orEmpty()
        val visibleRows = if (visibleItems.isEmpty()) IntRange.EMPTY
            else visibleItems.first().index..visibleItems.last().index
        viewModel.getShareUrl(shareUrl, scheduledStop, visibleRows)
            .take(1)
            .subscribe({ url: String? ->
                val intentPartager = Intent(Intent.ACTION_SEND)
                intentPartager.type = "text/plain"
                intentPartager.putExtra(Intent.EXTRA_TEXT, url)
                val startingIntent = Intent.createChooser(intentPartager, "Share this using...")
                startActivity(startingIntent)
            }, { Timber.e(it) }).addTo(autoDisposable)
    }

    // TODO check flow for this. I think it'll be better if we create a new instance (kill the prveious one),
    //  than using the same instance and just updating the stop
    fun updateStop(stop: ScheduledStop) {
        servicesAreLoaded = false
        if (isStopTimetable && isResumed) {
            pendingInitialNowScroll = false
            servicesAreLoaded = viewModel.prepareNowStopChange()
        }
        this.stop = stop
        viewModel.setText(requireContext())
    }

    class Builder {
        private var showCloseButton = false
        private var showSearchBar = true
        private var stop: ScheduledStop? = null
        private var tripSegment: TripSegment? = null
        private var bookingActions: ArrayList<String>? = null
        private var buttons: MutableList<TripKitButton> = mutableListOf()
        private var actionStream: PublishSubject<TripSegment>? = null
        private var fromPreview: Boolean = false
        private var showTitleIconInHeader: Boolean = false
        private var actionButtonTemplateProvider: ActionButtonTemplateProvider? = null

        fun withStop(stop: ScheduledStop?): Builder {
            this.stop = stop
            return this
        }

        fun withButton(id: String, layoutResourceId: Int): Builder {
            val b = TripKitButton(id, layoutResourceId)
            buttons.add(b)
            return this
        }

        fun withBookingAction(bookingActions: List<String>?): Builder {
            if (!bookingActions.isNullOrEmpty()) {
                val list = ArrayList<String>()
                list.addAll(bookingActions.toMutableList())
                this.bookingActions = list
            }
            return this
        }

        fun hideSearchBar(): Builder {
            showSearchBar = false
            return this
        }

        fun showCloseButton(): Builder {
            showCloseButton = true
            return this
        }

        fun withSegmentActionStream(actionStream: PublishSubject<TripSegment>?): Builder {
            this.actionStream = actionStream
            return this
        }

        fun withTripSegment(tripSegment: TripSegment): Builder {
            this.tripSegment = tripSegment
            return this
        }

        fun isFromPreview(fromPreview: Boolean): Builder {
            this.fromPreview = fromPreview
            return this
        }

        fun showTitleIconInHeader(show: Boolean): Builder {
            this.showTitleIconInHeader = show
            return this
        }

        fun withActionButtonTemplateProvider(provider: ActionButtonTemplateProvider): Builder {
            this.actionButtonTemplateProvider = provider
            return this
        }

        fun build(): TimetableFragment {
            val args = Bundle()
            val fragment = TimetableFragment()
            args.putParcelable(ARG_STOP, stop)
            args.putStringArrayList(ARG_BOOKING_ACTION, bookingActions)
            args.putBoolean(ARG_SHOW_CLOSE_BUTTON, showCloseButton)
            args.putBoolean(ARG_SHOW_SEARCH_FIELD, showSearchBar)
            fragment.arguments = args
            fragment.buttons = buttons
            fragment.segmentActionStream = actionStream
            fragment.cachedStop = stop
            fragment.cachedShowSearchBar = showSearchBar
            fragment._tripSegment = tripSegment
            fragment.fromPreview = fromPreview
            fragment.showTitleIconInHeader = showTitleIconInHeader
            fragment.cachedBookingActions = bookingActions
            fragment.actionButtonTemplateProvider = actionButtonTemplateProvider

            return fragment
        }
    }

}
