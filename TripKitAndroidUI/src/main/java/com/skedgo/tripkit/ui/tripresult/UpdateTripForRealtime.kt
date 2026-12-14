package com.skedgo.tripkit.ui.tripresult

import com.skedgo.tripkit.WheelchairTripRevalidator
import com.skedgo.tripkit.TripUpdater
import com.skedgo.tripkit.ui.routingresults.FetchingRealtimeStatusRepository
import com.skedgo.tripkit.ui.routingresults.TripGroupRepository
import io.reactivex.Observable
import io.reactivex.disposables.CompositeDisposable
import io.reactivex.functions.BiFunction
import io.reactivex.schedulers.Schedulers
import com.skedgo.tripkit.logging.ErrorLogger

import com.skedgo.tripkit.routing.Trip
import com.skedgo.tripkit.routing.TripGroup
import timber.log.Timber
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject

open class UpdateTripForRealtime @Inject internal constructor(
    private val tripGroupRepository: TripGroupRepository,
    private val errorLogger: ErrorLogger,
    private val fetchingRealtimeStatusRepository: FetchingRealtimeStatusRepository,
    private val tripUpdater: TripUpdater
) {
    private val subscriptions: CompositeDisposable = CompositeDisposable()

    fun start(getTripGroup: Observable<TripGroup>) {
        val inFlight = AtomicBoolean()
        Observable.interval(0, 10, TimeUnit.SECONDS, Schedulers.computation())
            .withLatestFrom(
                getTripGroup,
                BiFunction<Long, TripGroup, TripGroup> { _, tripGroup -> tripGroup })
            .filter { it.displayTrip?.hasQuickBooking()?.not() == true }
            .filter { it.displayTrip?.updateURL != null }
            .filter { inFlight.compareAndSet(false, true) }
            .flatMap { group ->
                startAsync(group, revalidate = true)
                    .concatMapCompletable { (trip, source) ->
                        tripGroupRepository.updateTrip(source.uuid(), trip.uuid, trip)
                            .onErrorComplete { error ->
                                errorLogger.trackError(error)
                                true
                            }
                    }
                    .toObservable<Unit>()
                    .doFinally { inFlight.set(false) }
            }
            .subscribe({}, errorLogger::logError)
            .run {
                subscriptions.add(this)
            }
    }

    fun startForBooking(getTripGroup: Observable<TripGroup>) {
        Observable.interval(0, 10, TimeUnit.SECONDS, Schedulers.computation())
            .withLatestFrom(
                getTripGroup,
                BiFunction<Long, TripGroup, TripGroup> { _, tripGroup -> tripGroup })
            .flatMap { startAsync(it) }
            .subscribe({
                tripGroupRepository.updateTrip(
                    it.second.uuid(),
                    it.first.uuid,
                    it.first
                )
                    .subscribe({}, errorLogger::trackError)
            }, errorLogger::logError)
            .run {
                subscriptions.add(this)
            }
    }

    private fun startAsync(
        group: TripGroup,
        revalidate: Boolean = false
    ): Observable<Pair<Trip, TripGroup>> {
        val original = group.displayTrip ?: return Observable.empty()
        val url = original.updateURL ?: return Observable.empty()
        if (original.hasQuickBooking()) return Observable.empty()

        return Observable.defer { tripUpdater.getUpdateAsync(url) }
            .subscribeOn(Schedulers.io())
            .onErrorResumeNext(Observable.empty())
            .concatMap { update ->
                if (revalidate) validateWheelchairUpdate(original, update) else Observable.just(update)
            }
            .doOnSubscribe { fetchingRealtimeStatusRepository.put(group.uuid(), true) }
            .doFinally { fetchingRealtimeStatusRepository.put(group.uuid(), false) }
            .map { trip ->
                trip.uuid = original.uuid
                trip.tripId = original.tripId
                trip.wheelchairRoutingUrl = original.wheelchairRoutingUrl
                trip to group
            }
    }

    private fun validateWheelchairUpdate(original: Trip, update: Trip): Observable<Trip> {
        val wheelchairRequired = original.wheelchairRoutingUrl != null || original.wheelchairAccessUnconfirmed ||
            original.segmentList.any { it.isWheelchair }
        if (!wheelchairRequired) return Observable.just(update)

        val explicitRestriction = update.segmentList.any { it.wheelchairAccessible == false }
        val walking = update.segmentList.any { it.isWalking && !it.isWheelchair }
        if (!walking && !explicitRestriction) {
            update.wheelchairAccessUnconfirmed = false
            return Observable.just(update)
        }

        update.wheelchairAccessUnconfirmed = true
        if (explicitRestriction || original.wheelchairRoutingUrl == null) return Observable.just(update)
        val revalidator = tripUpdater as? WheelchairTripRevalidator ?: return Observable.just(update)

        Timber.tag("WheelchairRevalidation").d("Conflicting realtime access mode. Revalidating the selected trip.")
        return revalidator.revalidateWheelchairRoute(original, update)
            .timeout(8, TimeUnit.SECONDS)
            .onErrorResumeNext(Observable.empty())
            .defaultIfEmpty(update)
            .doOnNext { trip ->
                Timber.tag("WheelchairRevalidation").d("Accessible route confirmed: %s", trip !== update)
            }
    }

    fun stop() {
        subscriptions.clear()
    }
}