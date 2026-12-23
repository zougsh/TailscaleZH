// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.prefs

import com.tailscale.ipn.tszh.data.AppLogPort
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LogViewModelTest {
  private class FakeLogPort(
      var content: String = "",
      var throwOnRead: Boolean = false,
      var throwOnClear: Boolean = false,
  ) : AppLogPort {
    var readCalls = 0
    var lastMaxLines = -1
    var clearCalls = 0

    override fun write(tag: String, message: String) {}

    override fun readTail(maxLines: Int): String {
      readCalls++
      lastMaxLines = maxLines
      if (throwOnRead) throw RuntimeException("read boom")
      return content
    }

    override fun clear() {
      clearCalls++
      if (throwOnClear) throw RuntimeException("clear boom")
      content = ""
    }
  }

  @Test
  fun loadReadsTail500AndSetsText() = runTest {
    val port = FakeLogPort(content = "line1\nline2")
    val vm = LogViewModel(port, backgroundScope)
    vm.load()
    assertEquals(1, port.readCalls)
    assertEquals(500, port.lastMaxLines)
    assertTrue(vm.ui.value.loaded)
    assertEquals("line1\nline2", vm.ui.value.text)
    assertNull(vm.ui.value.error)
  }

  @Test
  fun loadEmptyFileYieldsEmptyLoadedState() = runTest {
    val port = FakeLogPort(content = "")
    val vm = LogViewModel(port, backgroundScope)
    vm.load()
    assertEquals("", vm.ui.value.text)
    assertTrue(vm.ui.value.loaded)
    assertNull(vm.ui.value.error)
  }

  @Test
  fun readFailureSetsErrorAndLoaded() = runTest {
    val port = FakeLogPort(throwOnRead = true)
    val vm = LogViewModel(port, backgroundScope)
    vm.load()
    assertTrue(vm.ui.value.loaded)
    assertEquals("读取日志失败", vm.ui.value.error)
  }

  @Test
  fun clearCallsPortOnceAndResetsText() = runTest {
    val port = FakeLogPort(content = "abc")
    val vm = LogViewModel(port, backgroundScope)
    vm.load()
    vm.clear()
    assertEquals(1, port.clearCalls)
    assertEquals("", vm.ui.value.text)
    assertTrue(vm.ui.value.loaded)
    assertNull(vm.ui.value.error)
  }

  @Test
  fun clearFailureKeepsTextAndSetsError() = runTest {
    val port = FakeLogPort(content = "abc", throwOnClear = true)
    val vm = LogViewModel(port, backgroundScope)
    vm.load()
    vm.clear()
    assertEquals("abc", vm.ui.value.text)
    assertEquals("清空日志失败", vm.ui.value.error)
  }

  @Test
  fun refreshReloadsFromPort() = runTest {
    val port = FakeLogPort(content = "a")
    val vm = LogViewModel(port, backgroundScope)
    vm.load()
    port.content = "b"
    vm.refresh()
    assertEquals(2, port.readCalls)
    assertEquals("b", vm.ui.value.text)
  }

  @Test
  fun shareEmitsOnlyWhenTextNonBlank() = runTest {
    val port = FakeLogPort(content = "")
    val vm = LogViewModel(port, backgroundScope)
    val events = mutableListOf<String>()
    backgroundScope.launch { vm.shareEvents.collect { events += it } }
    vm.load()
    runCurrent()
    vm.share()
    runCurrent()
    assertTrue(events.isEmpty())

    port.content = "some log text"
    vm.load()
    vm.share()
    runCurrent()
    assertEquals(listOf("some log text"), events)
  }
}
