// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppPrefsTest {
  private class MemoryStore(
      var failWrites: Boolean = false,
      val values: MutableMap<String, Boolean> = mutableMapOf(),
  ) : KeyValueStore {
    var writes = 0

    override fun getBoolean(key: String, def: Boolean): Boolean = values[key] ?: def

    override fun putBoolean(key: String, value: Boolean): Boolean {
      writes++
      if (failWrites) return false
      values[key] = value
      return true
    }

    val longs: MutableMap<String, Long> = mutableMapOf()

    override fun getLong(key: String, def: Long): Long = longs[key] ?: def

    override fun putLong(key: String, value: Long): Boolean {
      if (failWrites) return false
      longs[key] = value
      return true
    }
  }

  @Test
  fun longRoundTripAndDefaults() {
    val store = MemoryStore()
    assertEquals(7L, store.getLong("missing", 7L))
    assertTrue(store.putLong("ts", 123456789012L))
    assertEquals(123456789012L, store.getLong("ts", 0L))
    store.failWrites = true
    assertFalse(store.putLong("ts", 1L))
    assertEquals(123456789012L, store.getLong("ts", 0L))
  }

  @Test
  fun defaultIsFalse() {
    val prefs = AutoConnectPrefs(MemoryStore())
    assertFalse(prefs.getAutoConnect())
  }

  @Test
  fun setTruePersistsAcrossInstances() {
    val store = MemoryStore()
    val prefs = AutoConnectPrefs(store)
    assertTrue(prefs.setAutoConnect(true))
    assertTrue(prefs.getAutoConnect())
    assertTrue(AutoConnectPrefs(store).getAutoConnect())
    assertTrue(store.writes == 1)
    assertTrue(store.values.containsKey(AutoConnectPrefs.KEY_AUTO_CONNECT))
  }

  @Test
  fun failedWriteReportsFalseAndKeepsOldValue() {
    val store = MemoryStore()
    val prefs = AutoConnectPrefs(store)
    assertTrue(prefs.setAutoConnect(true))
    store.failWrites = true
    assertFalse(prefs.setAutoConnect(false))
    assertTrue(prefs.getAutoConnect())
  }

  @Test
  fun writeFalsePersists() {
    val store = MemoryStore()
    val prefs = AutoConnectPrefs(store)
    prefs.setAutoConnect(true)
    assertTrue(prefs.setAutoConnect(false))
    assertFalse(prefs.getAutoConnect())
  }
}
