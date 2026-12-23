package com.skedgo.tripkit.ui.timetables

import android.os.Bundle
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.CreationExtras
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import io.reactivex.schedulers.TestScheduler
import io.reactivex.subjects.Subject
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TimetableSearchLifecycleTest {
    @After fun tearDown() = unmockkAll()

    @Test fun `query entered immediately before detail opens is applied on return`() {
        val query = query(TimetableFragment())
        val scheduler = TestScheduler()
        val before = query.debounce(500, TimeUnit.MILLISECONDS, scheduler).test()
        query.onNext("Surry Hills")
        scheduler.advanceTimeBy(250, TimeUnit.MILLISECONDS)
        before.dispose() // Fragment's ON_PAUSE clears the debounce subscription.

        val returned = query.debounce(500, TimeUnit.MILLISECONDS, scheduler).test()
        scheduler.advanceTimeBy(500, TimeUnit.MILLISECONDS)

        returned.assertValue("Surry Hills")
    }

    @Test fun `recreated timetable restores the query used by its visible search field`() {
        val original = fragment()
        original.onCreate(null)
        query(original).onNext("sUrRy Hi")
        val state = Bundle()
        original.onSaveInstanceState(state)

        val recreated = fragment()
        recreated.onCreate(state)

        query(recreated).test().assertValue("sUrRy Hi")
    }

    @Test fun `cleared query remains cleared after a pause`() {
        val query = query(TimetableFragment())
        query.onNext("zzNoSuchStop25402")
        query.onNext("")
        query.test().assertValue("")
    }

    private fun fragment(): TimetableFragment {
        val model = mockk<TimetableViewModel>(relaxed = true)
        every { model.showSearch } returns MutableLiveData(true)
        every { model.showCloseButton } returns MutableLiveData(true)
        val fragment = TimetableFragment().apply {
            viewModelFactory = TimetableViewModelFactory { model }
        }
        mockkObject(fragment)
        every { fragment.viewModelStore } returns ViewModelStore()
        every { fragment.defaultViewModelProviderFactory } returns ViewModelProvider.NewInstanceFactory()
        every { fragment.defaultViewModelCreationExtras } returns CreationExtras.Empty
        // Exercise the Fragment's saved query without attaching its map/Dagger host.
        Fragment::class.java.getDeclaredField("mChildFragmentManager")
            .apply { isAccessible = true }.set(fragment, mockk<FragmentManager>(relaxed = true))
        return fragment
    }

    @Suppress("UNCHECKED_CAST")
    private fun query(fragment: TimetableFragment): Subject<String> =
        TimetableFragment::class.java.getDeclaredField("filterThrottle")
            .apply { isAccessible = true }.get(fragment) as Subject<String>
}
