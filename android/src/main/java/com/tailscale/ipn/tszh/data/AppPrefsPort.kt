// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.data

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences

/** 应用私有偏好（不含任何接入码/密钥）。 */
interface AppPrefsPort {
  fun getAutoConnect(): Boolean

  /** 写入成功返回 true；失败返回 false，调用方负责提示并回退显示。 */
  fun setAutoConnect(value: Boolean): Boolean
}

interface KeyValueStore {
  fun getBoolean(key: String, def: Boolean): Boolean

  fun putBoolean(key: String, value: Boolean): Boolean

  fun getLong(key: String, def: Long): Long

  fun putLong(key: String, value: Long): Boolean
}

class AutoConnectPrefs(private val store: KeyValueStore) : AppPrefsPort {
  override fun getAutoConnect(): Boolean = store.getBoolean(KEY_AUTO_CONNECT, false)

  override fun setAutoConnect(value: Boolean): Boolean = store.putBoolean(KEY_AUTO_CONNECT, value)

  companion object {
    const val KEY_AUTO_CONNECT = "auto_connect"
  }
}

class SharedPrefsKeyValueStore(private val prefs: SharedPreferences) : KeyValueStore {
  override fun getBoolean(key: String, def: Boolean): Boolean =
      try {
        prefs.getBoolean(key, def)
      } catch (e: ClassCastException) {
        def
      }

  @SuppressLint("ApplySharedPref", "UseKtx")
  override fun putBoolean(key: String, value: Boolean): Boolean =
      try {
        prefs.edit().putBoolean(key, value).commit()
      } catch (e: Exception) {
        false
      }

  override fun getLong(key: String, def: Long): Long =
      try {
        prefs.getLong(key, def)
      } catch (e: ClassCastException) {
        def
      }

  @SuppressLint("ApplySharedPref", "UseKtx")
  override fun putLong(key: String, value: Long): Boolean =
      try {
        prefs.edit().putLong(key, value).commit()
      } catch (e: Exception) {
        false
      }
}

object AppPrefsFactory {
  const val PREFS_NAME = "tszh_prefs"

  fun createStore(context: Context): KeyValueStore =
      SharedPrefsKeyValueStore(
          context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      )

  fun create(context: Context): AppPrefsPort = AutoConnectPrefs(createStore(context))
}
