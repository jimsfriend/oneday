package com.oneday.app

import android.app.Application
import com.oneday.app.data.OneDayDatabase
import com.oneday.app.data.OneDayRepository

class OneDayApplication : Application() {
    val database: OneDayDatabase by lazy { OneDayDatabase.get(this) }
    val repository: OneDayRepository by lazy { OneDayRepository(database) }
}
