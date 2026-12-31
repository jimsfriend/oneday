package online.playtogether.diary

import android.app.Application
import online.playtogether.diary.data.OneDayDatabase
import online.playtogether.diary.data.OneDayRepository

class OneDayApplication : Application() {
    val database: OneDayDatabase by lazy { OneDayDatabase.get(this) }
    val repository: OneDayRepository by lazy { OneDayRepository(database) }
}
