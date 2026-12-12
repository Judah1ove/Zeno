package app.opentv

import android.app.Application
import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import app.opentv.data.db.OpenTvDatabase
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Test
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Opens a real v12 schema, upgrades through production migrations, and checks user rows survive. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],application=Application::class)
class StabilizationMigrationTest {
    @Test fun `v12 database upgrades without losing favorites programmes or provider data`()=runBlocking {
        val context=ApplicationProvider.getApplicationContext<Application>()
        val schema=JSONObject(javaClass.classLoader!!.getResourceAsStream("zeno-schema12.json")!!.bufferedReader().use{it.readText()}).getJSONObject("database")
        val path=context.getDatabasePath("opentv.db");path.parentFile!!.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(path,null).use { db ->
            val entities=schema.getJSONArray("entities")
            for(index in 0 until entities.length()) {
                val entity=entities.getJSONObject(index);val table=entity.getString("tableName")
                db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}",table))
                val indices=entity.getJSONArray("indices")
                for(i in 0 until indices.length()) db.execSQL(indices.getJSONObject(i).getString("createSql").replace("\${TABLE_NAME}",table))
                if(table in listOf("channels","sources","programmes","epg_feeds")) {
                    val values=ContentValues();val fields=entity.getJSONArray("fields")
                    for(i in 0 until fields.length()) {
                        val field=fields.getJSONObject(i);val column=field.getString("columnName")
                        if(!field.getBoolean("notNull")) continue
                        when(field.getString("affinity")) {"INTEGER"->values.put(column,1);"REAL"->values.put(column,1.0);else->values.put(column,"")}
                    }
                    when(table) {
                        "channels"->{values.put("name","Retained Channel");values.put("displayName","Retained Channel");values.put("streamId","retained");values.put("streamUrl","file:///retained.ts");values.put("favourite",1)}
                        "sources"->{values.put("kind","M3U");values.put("name","Retained Provider");values.put("url","https://example.invalid/retained.m3u")}
                        "epg_feeds"->{values.put("name","Retained Feed");values.put("url","https://fixture.invalid/guide");values.put("enabled",1)}
                        "programmes"->{values.put("title","Retained Programme");values.put("epgChannelId","retained");values.put("startUtcMillis",10);values.put("endUtcMillis",20)}
                    }
                    db.insertOrThrow(table,null,values)
                }
            }
            db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            db.execSQL("INSERT OR REPLACE INTO room_master_table(id,identity_hash) VALUES(42,?)",arrayOf(schema.getString("identityHash")))
            db.version=12
        }
        val upgraded=OpenTvDatabase.build(context)
        try {
            val channel=upgraded.channels().allForMatching().single()
            assertEquals("Retained Channel",channel.name);assertTrue(channel.favourite)
            assertEquals("Retained Provider",upgraded.sources().byId(1)!!.name)
            upgraded.openHelper.readableDatabase.query("SELECT title, releaseYear FROM programmes").use { cursor->
                assertTrue(cursor.moveToFirst());assertEquals("Retained Programme",cursor.getString(0));assertTrue(cursor.isNull(1))
            }
            assertEquals(100,upgraded.epgFeeds().all().single().priority)
            upgraded.epgFeeds().setPriority(1,10)
            upgraded.epgFeeds().setCacheHeaders(1,"saved-tag","saved-modified")
        } finally {upgraded.close()}
        val reopened=OpenTvDatabase.build(context)
        try {
            assertEquals(10,reopened.epgFeeds().all().single().priority)
            assertEquals("saved-tag",reopened.epgFeeds().all().single().etag)
            assertTrue(reopened.channels().byId(1)!!.favourite)
            assertEquals("Retained Provider",reopened.sources().byId(1)!!.name)
        } finally {reopened.close()}
        val constructor=app.opentv.core.AppSettings::class.java.getDeclaredConstructor(android.content.Context::class.java).apply {isAccessible=true}
        val saved=constructor.newInstance(context)
        saved.savedGuideChannelId=205;saved.savedGuideTime=123456L;saved.lastSuccessfulChannelId=205
        val restored=constructor.newInstance(context)
        assertEquals(205L,restored.savedGuideChannelId);assertEquals(123456L,restored.savedGuideTime);assertEquals(205L,restored.lastSuccessfulChannelId)
    }
}
