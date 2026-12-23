// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.help

import com.tailscale.ipn.BuildConfig
import com.tailscale.ipn.tszh.testutil.FakeStateSource
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HelpViewModelTest {
  @Test
  fun appVersionComesFromBuildConfig() = runTest {
    val source = FakeStateSource()
    val vm = HelpViewModel(source, backgroundScope)
    runCurrent()
    assertEquals("1.3.5", vm.ui.value.appVersion)
    assertEquals(BuildConfig.VERSION_NAME, vm.ui.value.appVersion)
  }

  @Test
  fun kernelVersionMissingShowsUnknown() = runTest {
    val source = FakeStateSource()
    source.kernelVersion.value = null
    val vm = HelpViewModel(source, backgroundScope)
    runCurrent()
    assertEquals("未知", vm.ui.value.kernelVersion)

    source.kernelVersion.value = "   "
    runCurrent()
    assertEquals("未知", vm.ui.value.kernelVersion)
  }

  @Test
  fun kernelVersionUpdatesFromFlow() = runTest {
    val source = FakeStateSource()
    source.kernelVersion.value = "1.107.261"
    val vm = HelpViewModel(source, backgroundScope)
    runCurrent()
    assertEquals("1.107.261", vm.ui.value.kernelVersion)

    source.kernelVersion.value = "1.108.0"
    runCurrent()
    assertEquals("1.108.0", vm.ui.value.kernelVersion)
  }

  @Test
  fun kernelVersionTextHelper() {
    assertEquals("未知", HelpViewModel.kernelVersionText(null))
    assertEquals("未知", HelpViewModel.kernelVersionText(""))
    assertEquals("未知", HelpViewModel.kernelVersionText("  "))
    assertEquals("1.107.261", HelpViewModel.kernelVersionText("1.107.261"))
  }
}
