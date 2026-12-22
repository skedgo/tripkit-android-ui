package com.skedgo.tripkit.ui.servicedetail

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.skedgo.rxtry.subscribeWithErrorHandling
import com.skedgo.tripkit.common.model.stop.ScheduledStop
import com.skedgo.tripkit.common.model.stop.ServiceStop
import com.skedgo.tripkit.ui.ARG_SHOW_CLOSE_BUTTON
import com.skedgo.tripkit.ui.R
import com.skedgo.tripkit.ui.TripKitUI
import com.skedgo.tripkit.ui.core.BaseFragment
import com.skedgo.tripkit.ui.core.addTo
import com.skedgo.tripkit.ui.databinding.ServiceDetailFragmentBinding
import com.skedgo.tripkit.ui.map.home.TripKitMapContributor
import com.skedgo.tripkit.ui.model.ServiceDetailDeparture
import com.skedgo.tripkit.ui.model.TimetableEntry
import com.skedgo.tripkit.ui.timetables.ARG_TIMETABLE_ENTRY
import com.skedgo.tripkit.ui.timetables.TimetableMapContributor
import io.reactivex.android.schedulers.AndroidSchedulers
import javax.inject.Inject

class ServiceDetailFragment : BaseFragment<ServiceDetailFragmentBinding>() {
    private companion object {
        const val ARG_SERVICE_DETAIL_DEPARTURE = "service_detail_departure"
    }

    interface OnScheduledStopClickListener {
        fun onScheduledStopClicked(stop: ServiceStop)
    }

    interface OnServiceDetailViewCreatedListener {
        fun onServiceDetailViewCreated(isTriggered: Boolean)
    }

    private var viewCreatedListener: OnServiceDetailViewCreatedListener? = null

    fun setOnServiceDetailViewCreatedListener(listener: OnServiceDetailViewCreatedListener?) {
        this.viewCreatedListener = listener
    }

    private var clickListener: MutableList<OnScheduledStopClickListener> = mutableListOf()
    fun addOnScheduledStopClickListener(callback: OnScheduledStopClickListener) {
        if (!clickListener.contains(callback)) {
            clickListener.add(callback)
        }
    }

    fun addOnScheduledStopClickListener(listener: (ServiceStop) -> Unit) {
        this.clickListener.add(object : OnScheduledStopClickListener {
            override fun onScheduledStopClicked(stop: ServiceStop) {
                listener(stop)
            }
        })
    }

    @Inject
    lateinit var viewModel: ServiceDetailViewModel
    private var stop: ScheduledStop? = null
    private var timetableEntry: TimetableEntry? = null

    private var initialScroll: ServiceDetailInitialScroll? = null
    private var stopMapFocus: ServiceStopMapFocus? = null
    private var mapContributor = TimetableMapContributor(this)
    fun contributor(): TripKitMapContributor = mapContributor

    override val layoutRes: Int
        get() = R.layout.service_detail_fragment

    override val observeAccessibility: Boolean = false

    override fun getDefaultViewForAccessibility(): View? = null

    override fun onAttach(context: Context) {
        TripKitUI.getInstance().inject(this);
        mapContributor.initialize()
        super.onAttach(context)
    }

    override fun onDestroy() {
        super.onDestroy()
        mapContributor.cleanup()
    }

    override fun onStart() {
        super.onStart()
        viewModel.startInformationAge()
        if (stop != null && timetableEntry != null) {
            viewModel.bindFullServiceRealtime(mapContributor.viewModel.fullServiceUpdates)
        }
    }

    override fun onStop() {
        viewModel.unbindRealtimeHeader()
        viewModel.stopInformationAge()
        super.onStop()
    }

    override fun onDestroyView() {
        viewModel.unbindRealtimeHeader()
        viewModel.stopInformationAge()
        initialScroll?.clear()
        initialScroll = null
        stopMapFocus?.clear()
        stopMapFocus = null
        super.onDestroyView()
    }

    override fun onResume() {
        super.onResume()
        viewModel.onItemClicked
            .observeOn(AndroidSchedulers.mainThread())
            .subscribeWithErrorHandling { stop ->
                this.clickListener.forEach {
                    it.onScheduledStopClicked(stop)
                }
                val focus = stopMapFocus ?: ServiceStopMapFocus(requireView()).also {
                    stopMapFocus = it
                }
                focus.select { mapContributor.serviceStopClick(stop) }
            }.addTo(autoDisposable)
    }

    override fun onCreated(savedInstance: Bundle?) {
        binding.lifecycleOwner = viewLifecycleOwner
        binding.viewModel = viewModel
        binding.placeInformationAboveStops()
        viewModel.serviceShareUrl.observe(viewLifecycleOwner) { url ->
            binding.shareButton.isVisible = url != null
        }
        binding.shareButton.setOnClickListener {
            val url = viewModel.serviceShareUrl.value ?: return@setOnClickListener
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, url)
            }
            startActivity(Intent.createChooser(send, null))
        }
        binding.content.occupancyList.layoutManager =
            LinearLayoutManager(context, RecyclerView.HORIZONTAL, false)
        stop = arguments?.getParcelable(ARG_STOP)
        timetableEntry = arguments?.getParcelable<TimetableEntry>(ARG_TIMETABLE_ENTRY)?.apply {
            serviceDetailDeparture = arguments?.getParcelable<ServiceDetailDeparture>(ARG_SERVICE_DETAIL_DEPARTURE)
        }
        val showCloseButton =
            arguments?.getBoolean(com.skedgo.tripkit.ui.timetables.ARG_SHOW_CLOSE_BUTTON, false)
                ?: false
        viewModel.showCloseButton.set(showCloseButton)
        binding.closeButton.setOnClickListener(onCloseButtonListener)
        viewModel.setAlerts(timetableEntry?.alerts?.filterNotNull())

        val entry = timetableEntry
        if (entry != null) {
            initialScroll = ServiceDetailInitialScroll(
                binding.content.root as androidx.core.widget.NestedScrollView,
                binding.content.recyclerView,
                ServiceDetailInitialSelection(
                    entry.startStopCode ?: stop?.code,
                    entry.serviceTime.takeIf { it > 0 } ?: entry.startTimeInSecs
                )
            ) { viewModel.items.get().orEmpty().map { it.stop } }
        }

        // Notify listener that onViewCreated is triggered
        viewCreatedListener?.onServiceDetailViewCreated(true)
        if (stop != null && timetableEntry != null) {
            viewModel.setup(stop!!, timetableEntry!!)
            mapContributor.setStop(stop)
            mapContributor.setService(timetableEntry)
        }

    }

    class Builder {
        private var stop: ScheduledStop? = null
        private var timetableEntry: TimetableEntry? = null
        private var showCloseButton = false
        private var viewCreatedListener: ServiceDetailFragment.OnServiceDetailViewCreatedListener? = null

        fun withTimetableEntry(timetableEntry: TimetableEntry?): Builder {
            this.timetableEntry = timetableEntry
            return this
        }

        fun showCloseButton(): Builder {
            showCloseButton = true
            return this
        }

        fun withStop(stop: ScheduledStop?): Builder {
            this.stop = stop
            return this
        }

        fun withViewCreatedListener(listener: ServiceDetailFragment.OnServiceDetailViewCreatedListener): Builder {
            this.viewCreatedListener = listener
            return this
        }

        fun build(): ServiceDetailFragment {
            val args = Bundle()
            val fragment = ServiceDetailFragment()
            args.putParcelable(ARG_STOP, stop)
            args.putParcelable(ARG_TIMETABLE_ENTRY, timetableEntry)
            args.putParcelable(ARG_SERVICE_DETAIL_DEPARTURE, timetableEntry?.serviceDetailDeparture)
            args.putBoolean(ARG_SHOW_CLOSE_BUTTON, showCloseButton)
            fragment.arguments = args
            // Set the listener in the fragment
            fragment.setOnServiceDetailViewCreatedListener(viewCreatedListener)
            return fragment
        }
    }

}

/** Keep the bound information card visible when the standalone stop list auto-scrolls. */
internal fun ServiceDetailFragmentBinding.placeInformationAboveStops() {
    val panel = content.motionLayout
    val panelTopMargin = (panel.layoutParams as ViewGroup.MarginLayoutParams).topMargin
    (panel.parent as ViewGroup).removeView(panel)
    serviceInformation.addView(panel, FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { topMargin = panelTopMargin })
}
