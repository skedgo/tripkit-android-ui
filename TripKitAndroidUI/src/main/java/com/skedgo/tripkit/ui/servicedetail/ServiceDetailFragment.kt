package com.skedgo.tripkit.ui.servicedetail

import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.skedgo.rxtry.subscribeWithErrorHandling
import com.skedgo.tripkit.common.model.stop.ScheduledStop
import com.skedgo.tripkit.common.model.stop.ServiceStop
import com.skedgo.tripkit.ui.ARG_SHOW_CLOSE_BUTTON
import com.skedgo.tripkit.ui.TripKitUI
import com.skedgo.tripkit.ui.core.BaseTripKitFragment
import com.skedgo.tripkit.ui.core.addTo
import com.skedgo.tripkit.ui.databinding.ServiceDetailFragmentBinding
import com.skedgo.tripkit.ui.map.home.TripKitMapContributor
import com.skedgo.tripkit.ui.model.ServiceDetailDeparture
import com.skedgo.tripkit.ui.model.TimetableEntry
import com.skedgo.tripkit.ui.timetables.ARG_TIMETABLE_ENTRY
import com.skedgo.tripkit.ui.timetables.TimetableMapContributor
import io.reactivex.android.schedulers.AndroidSchedulers
import javax.inject.Inject

class ServiceDetailFragment : BaseTripKitFragment() {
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
    lateinit var binding: ServiceDetailFragmentBinding
    private var stop: ScheduledStop? = null
    private var timetableEntry: TimetableEntry? = null

    private var stopMapFocus: ServiceStopMapFocus? = null
    private var mapContributor = TimetableMapContributor(this)
    fun contributor(): TripKitMapContributor = mapContributor

    override fun onAttach(context: Context) {
        TripKitUI.getInstance().inject(this);
        mapContributor.initialize()
        super.onAttach(context)
    }

    override fun onDestroy() {
        super.onDestroy()
        mapContributor.cleanup()
    }

    override fun onDestroyView() {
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

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        binding = ServiceDetailFragmentBinding.inflate(layoutInflater)
        binding.lifecycleOwner = viewLifecycleOwner
        binding.viewModel = viewModel
        binding.content.occupancyList.layoutManager =
            LinearLayoutManager(context, RecyclerView.HORIZONTAL, false)

        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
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

        // Notify listener that onViewCreated is triggered
        viewCreatedListener?.onServiceDetailViewCreated(true)
    }

    override fun onActivityCreated(savedInstanceState: Bundle?) {
        super.onActivityCreated(savedInstanceState)
        if (stop != null && timetableEntry != null) {
            viewModel.setup(stop!!, timetableEntry!!)
            mapContributor.setStop(stop)
            mapContributor.setService(timetableEntry)
        }

        (mapContributor as? TimetableMapContributor)?.let { contributor ->
            contributor.formattedElapsedTime.observe(viewLifecycleOwner) { formattedTime ->
                // Handle the formatted time in the fragment
                handleFormattedElapsedTime(formattedTime)
            }
        }
    }

    private fun handleFormattedElapsedTime(formattedTime: String) {
        viewModel.apply {
            lastUpdatedText.set(formattedTime)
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
