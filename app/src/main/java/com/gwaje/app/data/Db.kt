package com.gwaje.app.data

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class Db(context: Context, private val backupDir: File) :
    SQLiteOpenHelper(context, "gwaje.db", null, Schema.version) {

    override fun onConfigure(db: SQLiteDatabase) = db.setForeignKeyConstraintsEnabled(true)

    override fun onCreate(db: SQLiteDatabase) = migrate(db, 0, Schema.version)

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // 백업이 실패하면 예외가 나고, 업데이트 전 상태가 그대로 남는다.
        writeBackup(backupDir, "업데이트전-v$oldVersion", Backup.dump(db, oldVersion, "upgrade"))
        migrate(db, oldVersion, newVersion)
    }

    companion object {
        fun migrate(db: SQLiteDatabase, from: Int, to: Int) {
            for (v in from until to) Schema.steps[v].forEach { db.execSQL(it) }
        }

        fun writeBackup(dir: File, label: String, json: JSONObject): File {
            dir.mkdirs()
            val file = File(dir, "$label-${System.currentTimeMillis()}.json")
            file.writeText(json.toString())
            return file
        }
    }
}

object Backup {
    private const val FORMAT = "gwaje-backup"

    /**
     * 안드로이드 14 이하는 같은 문장의 이전 실행 결과에서 열 이름을 가져와, 구조를 바꾼 뒤에도 새 열을 빠뜨린다.
     * 구조 버전마다 문장이 달라지게 해서 막는다.
     */
    private fun tag(schema: Int) = "/* v$schema */"

    fun dump(db: SQLiteDatabase, schema: Int, app: String): JSONObject {
        val tables = JSONObject()
        val names = db.rawQuery(
            "SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' AND name <> 'android_metadata'", null
        ).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
        for (name in names) {
            val rows = JSONArray()
            db.rawQuery("SELECT * FROM $name ORDER BY id ${tag(schema)}", null).use { c ->
                while (c.moveToNext()) {
                    val row = JSONObject()
                    for (i in 0 until c.columnCount) {
                        val v: Any = when (c.getType(i)) {
                            Cursor.FIELD_TYPE_NULL -> JSONObject.NULL
                            Cursor.FIELD_TYPE_INTEGER -> c.getLong(i)
                            else -> c.getString(i)
                        }
                        row.put(c.getColumnName(i), v)
                    }
                    rows.put(row)
                }
            }
            tables.put(name, rows)
        }
        return JSONObject().put("format", FORMAT).put("schema", schema).put("app", app)
            .put("exportedAt", System.currentTimeMillis()).put("tables", tables)
    }

    /** 호출하는 쪽의 트랜잭션 안에서 실행한다. 중간에 실패하면 전부 되돌아간다. */
    fun restore(db: SQLiteDatabase, json: JSONObject) {
        if (json.optString("format") != FORMAT) throw RuleException("이 앱의 백업 파일이 아닙니다.")
        val schema = json.getInt("schema")
        if (schema > Schema.version) throw RuleException("더 새로운 버전의 앱에서 만든 백업입니다. 앱을 먼저 업데이트하세요.")
        if (schema < 1) throw RuleException("백업 파일의 버전 정보가 잘못되었습니다.")
        val tables = json.getJSONObject("tables")
        Schema.tables.asReversed().forEach { db.execSQL("DROP TABLE IF EXISTS $it") }
        // 백업 당시 구조로 만든 뒤 데이터를 넣고, 현재 구조까지 올린다.
        Db.migrate(db, 0, schema)
        for (name in Schema.tables) {
            val rows = tables.optJSONArray(name) ?: continue
            val known = db.rawQuery("SELECT * FROM $name LIMIT 0 ${tag(schema)}", null).use { it.columnNames.toSet() }
            for (i in 0 until rows.length()) {
                val row = rows.getJSONObject(i)
                val cols = row.keys().asSequence().toList()
                if (!known.containsAll(cols)) throw RuleException("백업 파일의 구조가 맞지 않습니다: $name")
                val args = cols.map { if (row.isNull(it)) null else row.get(it) }.toTypedArray<Any?>()
                db.execSQL("INSERT INTO $name(${cols.joinToString()}) VALUES(${cols.joinToString { "?" }})", args)
            }
        }
        Db.migrate(db, schema, Schema.version)
    }
}
