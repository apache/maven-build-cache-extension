/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
package org.apache.maven.buildcache.checksum;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.apache.maven.buildcache.hash.HashFactory;
import org.apache.maven.buildcache.xml.build.DigestItem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class DigestUtilsTest {

    @TempDir
    private Path basedir;

    @Test
    void fileWithACharsetUnknownToJavaIsStillHashed() throws Exception {
        // Detected as HZ-GB-2312, which Java does not support
        Path file = basedir.resolve("chinese.txt");
        Files.write(file, "~{<:Ky2;S{#,NpJ)l6HK!#~}\n".getBytes(StandardCharsets.US_ASCII));

        DigestItem item = DigestUtils.file(HashFactory.XX.createChecksum(2), basedir, file);

        assertEquals("HZ-GB-2312", item.getCharset());
        assertNotNull(item.getHash());
    }
}
