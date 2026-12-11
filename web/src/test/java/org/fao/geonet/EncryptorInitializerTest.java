/*
 * Copyright (C) 2001-2026 Food and Agriculture Organization of the
 * United Nations (FAO-UN), United Nations World Food Programme (WFP)
 * and United Nations Environment Programme (UNEP)
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or (at
 * your option) any later version.
 *
 * This program is distributed in the hope that it will be useful, but
 * WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU
 * General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program; if not, write to the Free Software
 * Foundation, Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301, USA
 *
 * Contact: Jeroen Ticheler - FAO - Viale delle Terme di Caracalla 2,
 * Rome - Italy. email: geonetwork@osgeo.org
 */
package org.fao.geonet;

import org.h2.jdbcx.JdbcDataSource;
import org.jasypt.encryption.pbe.StandardPBEStringEncryptor;
import org.junit.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class EncryptorInitializerTest {
    @Test
    public void rotatesDistinctHarvesterPasswordsAndDoiPassword() throws Exception {
        final JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:encryptor-rotation;NON_KEYWORDS=VALUE");
        final StandardPBEStringEncryptor previousKey = encryptor("previous-test-key");
        final StandardPBEStringEncryptor nextKey = encryptor("next-test-key");

        try (Connection connection = dataSource.getConnection(); Statement sql = connection.createStatement()) {
            sql.execute("CREATE TABLE Settings (name VARCHAR PRIMARY KEY, value VARCHAR, encrypted CHAR)");
            sql.execute("CREATE TABLE HarvesterSettings (id INTEGER PRIMARY KEY, name VARCHAR, value VARCHAR)");
            sql.execute("CREATE TABLE Mapservers (id INTEGER PRIMARY KEY, password VARCHAR)");
            sql.execute("CREATE TABLE Doiservers (id INTEGER PRIMARY KEY, password VARCHAR)");
            try (PreparedStatement insert = connection.prepareStatement(
                "INSERT INTO HarvesterSettings (id, name, value) VALUES (?, 'password', ?)")) {
                insert.setInt(1, 21);
                insert.setString(2, previousKey.encrypt("first-harvester"));
                insert.executeUpdate();
                insert.setInt(1, 37);
                insert.setString(2, previousKey.encrypt("second-harvester"));
                insert.executeUpdate();
            }
            try (PreparedStatement insert = connection.prepareStatement(
                "INSERT INTO Doiservers (id, password) VALUES (9, ?)")) {
                insert.setString(1, previousKey.encrypt("doi-server"));
                insert.executeUpdate();
            }

            final EncryptorInitializer initializer = new EncryptorInitializer();
            initializer.dataSource = dataSource;
            initializer.encryptor = nextKey;
            ReflectionTestUtils.invokeMethod(initializer, "updateDb", previousKey);

            try (ResultSet passwords = sql.executeQuery("SELECT value FROM HarvesterSettings ORDER BY id")) {
                assertTrue(passwords.next());
                assertEquals("first-harvester", nextKey.decrypt(passwords.getString(1)));
                assertTrue(passwords.next());
                assertEquals("second-harvester", nextKey.decrypt(passwords.getString(1)));
                assertFalse(passwords.next());
            }
            try (ResultSet password = sql.executeQuery("SELECT password FROM Doiservers WHERE id = 9")) {
                assertTrue(password.next());
                assertEquals("doi-server", nextKey.decrypt(password.getString(1)));
            }
        }
    }

    private static StandardPBEStringEncryptor encryptor(String password) {
        final StandardPBEStringEncryptor encryptor = new StandardPBEStringEncryptor();
        encryptor.setAlgorithm("PBEWithMD5AndDES");
        encryptor.setPassword(password);
        encryptor.initialize();
        return encryptor;
    }
}
