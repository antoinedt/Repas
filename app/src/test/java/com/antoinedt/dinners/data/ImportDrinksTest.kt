package com.antoinedt.dinners.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/** Bringing in a Drive copy only adds: what the phone already has is never replaced or removed. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ImportDrinksTest {
    @Test
    fun importAddsOnly() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        val repo = Repository(db)
        val d1 = LocalDate.of(2026, 12, 14)
        val d2 = LocalDate.of(2026, 12, 15)
        val curry = db.recipeDao().insert(Recipe(name = "Curry"))
        repo.addDinner(d1, curry)
        repo.setDrinks(d1, 1)

        val remote = Backup.Content(
            recipes = listOf(Recipe(name = "curry"), Recipe(name = "Pâtes")),
            dinners = listOf(d1 to "Curry", d2 to "Pâtes"),
            drinks = listOf(d1 to 4, d2 to 0),
        )
        val added = repo.importBackup(remote)

        assertEquals(1, added.recipes)
        assertEquals(1, added.dinners)
        assertEquals(1, added.drinkDays)
        val drinks = db.drinkDao().getAll().associate { LocalDate.ofEpochDay(it.epochDay) to it.count }
        assertEquals(mapOf(d1 to 1, d2 to 0), drinks)
        assertEquals(2, db.recipeDao().getAll().size)
        assertEquals(2, db.dinnerDao().getAll().size)

        // Same copy again: nothing new.
        assertEquals(0, repo.importBackup(remote).total)
        db.close()
    }
}
