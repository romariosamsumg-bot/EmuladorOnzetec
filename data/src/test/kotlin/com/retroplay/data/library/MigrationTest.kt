package com.retroplay.data.library

import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Quem já tem o app instalado não pode perder a biblioteca ao atualizar. */
@RunWith(RobolectricTestRunner::class)
class MigrationTest {

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), LibraryDatabase::class.java)

    @Test
    fun `v1 para v2 mantem os jogos e adiciona nome personalizado`() {
        helper.createDatabase("migracao.db", 1).use { db ->
            db.execSQL("INSERT INTO folder(id, uri, source, display_name, is_default, added_at) VALUES (1, '/Jogos', 'FILE', 'Jogos', 1, 0)")
            db.execSQL(
                "INSERT INTO game(uri, source, folder_id, file_name, size_bytes, last_modified, system, title, dat_name, region, year, developer, genre, players, thumbs, thumb_name, crc, status, romset_status, missing_files, corrupted, is_favorite, play_count, added_at, play_time_ms) " +
                    "VALUES ('/Jogos/a.sfc', 'FILE', 1, 'a.sfc', 10, 1, 'snes', 'Mario', null, null, null, null, null, null, 0, null, null, 'IDENTIFIED', 'NOT_APPLICABLE', 0, 0, 1, 3, 0, 0)",
            )
        }
        helper.runMigrationsAndValidate("migracao.db", 2, true, MIGRATION_1_2).use { db ->
            db.query("SELECT title, is_favorite, play_count, custom_title FROM game").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("Mario", c.getString(0))
                assertEquals(1, c.getInt(1))
                assertEquals(3, c.getInt(2))
                assertTrue(c.isNull(3))
            }
        }
    }

    @Test
    fun `v2 para v3 leva favoritos e historico para o perfil 1`() {
        helper.createDatabase("migracao3.db", 2).use { db ->
            db.execSQL("INSERT INTO folder(id, uri, source, display_name, is_default, added_at) VALUES (1, '/Jogos', 'FILE', 'Jogos', 1, 0)")
            val cols = "uri, source, folder_id, file_name, size_bytes, last_modified, system, title, thumbs, status, romset_status, missing_files, corrupted, is_favorite, play_count, last_played_at, added_at, play_time_ms, custom_title"
            db.execSQL("INSERT INTO game($cols) VALUES ('/Jogos/Super Mario World (USA).sfc', 'FILE', 1, 'Super Mario World (USA).sfc', 10, 1, 'snes', 'Mario', 0, 'IDENTIFIED', 'NOT_APPLICABLE', 0, 0, 1, 3, 500, 0, 9000, 'Meu Mario')")
            db.execSQL("INSERT INTO game($cols) VALUES ('/Jogos/sonic.md', 'FILE', 1, 'sonic.md', 10, 1, 'megadrive', 'Sonic', 0, 'IDENTIFIED', 'NOT_APPLICABLE', 0, 0, 0, 0, null, 0, 0, null)")
            db.execSQL("INSERT INTO game($cols) VALUES ('/Jogos/x.bin', 'FILE', 1, 'x.bin', 10, 1, null, 'x', 0, 'NEEDS_SYSTEM', 'NOT_APPLICABLE', 0, 1, 0, 0, null, 0, 0, null)")
        }
        helper.runMigrationsAndValidate("migracao3.db", 3, true, MIGRATION_2_3).use { db ->
            db.query("SELECT name FROM profile WHERE id = 1").use { c -> assertTrue(c.moveToFirst()); assertEquals("Jogador 1", c.getString(0)) }
            db.query("SELECT game_key, custom_title FROM game ORDER BY id").use { c ->
                assertTrue(c.moveToFirst()); assertEquals("snes/Super Mario World (USA)", c.getString(0)); assertEquals("Meu Mario", c.getString(1))
                assertTrue(c.moveToNext()); assertEquals("megadrive/sonic", c.getString(0))
                assertTrue(c.moveToNext()); assertTrue(c.isNull(0))
            }
            db.query("SELECT profile_id, game_key, favorite, play_count, last_played_at, play_time_ms FROM play_stats").use { c ->
                assertEquals(1, c.count)
                assertTrue(c.moveToFirst())
                assertEquals(1L, c.getLong(0)); assertEquals("snes/Super Mario World (USA)", c.getString(1))
                assertEquals(1, c.getInt(2)); assertEquals(3, c.getInt(3)); assertEquals(500L, c.getLong(4)); assertEquals(9000L, c.getLong(5))
            }
        }
    }

    @Test
    fun `v3 para v4 transforma neo geo em arcade sem perder historico`() {
        helper.createDatabase("migracao4.db", 3).use { db ->
            db.execSQL("INSERT INTO folder(id, uri, source, display_name, is_default, added_at) VALUES (1, '/Jogos', 'FILE', 'Jogos', 1, 0)")
            val cols = "uri, source, folder_id, file_name, size_bytes, last_modified, system, title, thumbs, status, romset_status, missing_files, corrupted, added_at, game_key, custom_title"
            db.execSQL("INSERT INTO game($cols) VALUES ('/Jogos/Neo Geo/mslug.zip', 'FILE', 1, 'mslug.zip', 10, 5, 'neogeo', 'Metal Slug', 0, 'IDENTIFIED', 'COMPLETE', 0, 0, 0, 'neogeo/mslug', 'Meu Metal Slug')")
            db.execSQL("INSERT INTO game($cols) VALUES ('/Jogos/mario.sfc', 'FILE', 1, 'mario.sfc', 10, 5, 'snes', 'Mario', 0, 'IDENTIFIED', 'NOT_APPLICABLE', 0, 0, 0, 'snes/mario', null)")
            db.execSQL("INSERT INTO play_stats VALUES (1, 'neogeo/mslug', 1, 7, 900, 60000)")
            db.execSQL("INSERT INTO bios(system, set_name, uri, folder_id, complete) VALUES ('neogeo', 'neogeo', '/Jogos/BIOS/neogeo.zip', 1, 1)")
        }
        helper.runMigrationsAndValidate("migracao4.db", 4, true, MIGRATION_3_4).use { db ->
            db.query("SELECT system, game_key, custom_title, last_modified, core_hint FROM game ORDER BY id").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("arcade", c.getString(0)); assertEquals("arcade/mslug", c.getString(1)); assertEquals("Meu Metal Slug", c.getString(2))
                assertEquals(-1L, c.getLong(3)) // reavaliado na próxima varredura
                assertTrue(c.isNull(4))
                assertTrue(c.moveToNext())
                assertEquals("snes", c.getString(0)); assertEquals(5L, c.getLong(3))
            }
            db.query("SELECT game_key, favorite, play_count FROM play_stats").use { c ->
                assertTrue(c.moveToFirst()); assertEquals("arcade/mslug", c.getString(0)); assertEquals(1, c.getInt(1)); assertEquals(7, c.getInt(2))
            }
            db.query("SELECT system FROM bios").use { c -> assertTrue(c.moveToFirst()); assertEquals("arcade", c.getString(0)) }
        }
    }

    @Test
    fun `v4 para v5 mantem os perfis e os marca como nao configurados`() {
        helper.createDatabase("migracao5.db", 4).use { db ->
            db.execSQL("INSERT INTO profile(id, name, color, created_at) VALUES (1, 'Pai', 1, 0), (2, 'Ana', 2, 0)")
        }
        helper.runMigrationsAndValidate("migracao5.db", 5, true, MIGRATION_4_5).use { db ->
            db.query("SELECT name, avatar, accent FROM profile ORDER BY id").use { c ->
                c.moveToFirst()
                assertEquals("Pai", c.getString(0))
                assertTrue(c.isNull(1))
                assertEquals("LARANJA", c.getString(2))
                c.moveToNext()
                assertEquals("Ana", c.getString(0))
            }
        }
    }

    @Test
    fun `v5 para v6 mantem a bios e deixa o status por nucleo vazio`() {
        helper.createDatabase("migracao6.db", 5).use { db ->
            db.execSQL("INSERT INTO bios(system, set_name, uri, folder_id, complete) VALUES ('arcade', 'neogeo', '/x/neogeo.zip', 1, 1)")
        }
        helper.runMigrationsAndValidate("migracao6.db", 6, true, MIGRATION_5_6).use { db ->
            db.query("SELECT set_name, complete, core_status FROM bios").use { c ->
                c.moveToFirst()
                assertEquals("neogeo", c.getString(0))
                assertEquals(1, c.getInt(1))
                assertEquals("", c.getString(2))
            }
        }
    }

    @Test
    fun `v7 para v8 mantem o historico e nenhum jogo vem zerado`() {
        helper.createDatabase("migracao8.db", 7).use { db ->
            db.execSQL("INSERT INTO play_stats(profile_id, game_key, favorite, play_count, last_played_at, play_time_ms) VALUES (1, 'snes/smw', 1, 3, 100, 5000)")
        }
        helper.runMigrationsAndValidate("migracao8.db", 8, true, MIGRATION_7_8).use { db ->
            db.query("SELECT favorite, play_count, play_time_ms, completed_at FROM play_stats").use { c ->
                c.moveToFirst()
                assertEquals(1, c.getInt(0))
                assertEquals(3, c.getInt(1))
                assertEquals(5000L, c.getLong(2))
                assertTrue(c.isNull(3))
            }
        }
    }

    @Test
    fun `v8 para v9 mantem o historico e a primeira vez fica em branco`() {
        helper.createDatabase("migracao9.db", 8).use { db ->
            db.execSQL("INSERT INTO play_stats(profile_id, game_key, favorite, play_count, last_played_at, play_time_ms, completed_at) VALUES (1, 'snes/smw', 1, 3, 100, 5000, 200)")
        }
        helper.runMigrationsAndValidate("migracao9.db", 9, true, MIGRATION_8_9).use { db ->
            db.query("SELECT play_count, last_played_at, completed_at, first_played_at FROM play_stats").use { c ->
                c.moveToFirst()
                assertEquals(3, c.getInt(0))
                assertEquals(100L, c.getLong(1))
                assertEquals(200L, c.getLong(2))
                assertTrue(c.isNull(3))
            }
        }
    }

    @Test
    fun `v9 para v10 deixa todos adultos e sem PIN`() {
        helper.createDatabase("migracao10.db", 9).use { db ->
            db.execSQL("INSERT INTO profile(id, name, color, created_at, avatar, accent) VALUES (2, 'Ana', 7, 5, 'gato', 'VERDE')")
        }
        helper.runMigrationsAndValidate("migracao10.db", 10, true, MIGRATION_9_10).use { db ->
            db.query("SELECT name, avatar, kind, pin_hash FROM profile WHERE id = 2").use { c ->
                c.moveToFirst()
                assertEquals("Ana", c.getString(0))
                assertEquals("gato", c.getString(1))
                assertEquals("ADULT", c.getString(2))
                assertTrue(c.isNull(3))
            }
        }
    }

    @Test
    fun `v10 para v11 marca os nao identificados para nova leitura`() {
        helper.createDatabase("migracao11.db", 10).use { db ->
            val cols = "uri, source, folder_id, file_name, size_bytes, last_modified, title, thumbs, status, romset_status, missing_files, corrupted, added_at"
            db.execSQL("INSERT INTO game(id, $cols) VALUES (1, 'u1', 'FILE', 1, 'ocarina-redux.7z', 1, 500, 'ocarina-redux', 0, 'UNIDENTIFIED', 'NONE', 0, 0, 1)")
            db.execSQL("INSERT INTO game(id, $cols) VALUES (2, 'u2', 'FILE', 1, 'smw.sfc', 1, 600, 'Super Mario World', 1, 'IDENTIFIED', 'NONE', 0, 0, 1)")
        }
        helper.runMigrationsAndValidate("migracao11.db", 11, true, MIGRATION_10_11).use { db ->
            db.query("SELECT id, last_modified, based_on, user_match FROM game ORDER BY id").use { c ->
                c.moveToFirst()
                assertEquals(-1L, c.getLong(1))
                assertTrue(c.isNull(2) && c.isNull(3))
                c.moveToNext()
                assertEquals(600L, c.getLong(1))
            }
        }
    }

    @Test
    fun `v11 para v12 abre a nota e a data da ficha vazias`() {
        helper.createDatabase("migracao12.db", 11).use { db ->
            val cols = "uri, source, folder_id, file_name, size_bytes, last_modified, title, thumbs, status, romset_status, missing_files, corrupted, added_at"
            db.execSQL("INSERT INTO game(id, $cols, based_on) VALUES (1, 'u1', 'FILE', 1, 'x.7z', 1, 500, 'X', 0, 'IDENTIFIED', 'NONE', 0, 0, 1, 'Zelda')")
        }
        helper.runMigrationsAndValidate("migracao12.db", 12, true, MIGRATION_11_12).use { db ->
            db.query("SELECT based_on, rating, rating_source, rating_reviews, facts_at FROM game").use { c ->
                c.moveToFirst()
                assertEquals("Zelda", c.getString(0))
                assertTrue((1..4).all { c.isNull(it) })
            }
        }
    }
}
