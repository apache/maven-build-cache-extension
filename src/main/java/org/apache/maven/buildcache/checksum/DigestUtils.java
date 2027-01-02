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

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

import org.apache.commons.io.FilenameUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Strings;
import org.apache.maven.buildcache.hash.HashChecksum;
import org.apache.maven.buildcache.xml.build.DigestItem;
import org.mozilla.universalchardet.UniversalDetector;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static java.nio.charset.StandardCharsets.UTF_8;

/**
 * DigestUtils
 */
public class DigestUtils {

    private static final Logger LOGGER = LoggerFactory.getLogger(DigestUtils.class);

    private static final ThreadLocal<UniversalDetector> ENCODING_DETECTOR =
            ThreadLocal.withInitial(() -> new UniversalDetector(null));

    public static DigestItem pom(HashChecksum checksum, String effectivePom) {
        return item("pom", effectivePom, checksum.update(effectivePom.getBytes(UTF_8)));
    }

    public static DigestItem file(HashChecksum checksum, Path basedir, Path file) throws IOException {
        byte[] content = Files.readAllBytes(file);
        String normalized = normalize(basedir, file);
        checksum.update(normalized.getBytes(UTF_8));
        DigestItem item = item("file", normalized, checksum.update(content));
        try {
            populateContentDetails(file, content, item);
        } catch (IOException | IllegalArgumentException exception) {
            // these details are only informative, and the detected charset may not exist in this JVM
            LOGGER.debug("Failed to read content details of file {}", normalized, exception);
        }
        return item;
    }

    private static void populateContentDetails(Path file, byte[] content, DigestItem item) throws IOException {
        String contentType = Files.probeContentType(file);
        if (contentType != null) {
            item.setContent(contentType);
        }
        final boolean binary = isBinary(contentType);
        item.setIsText(isText(contentType) ? "yes" : binary ? "no" : "unknown");
        if (!binary) { // probing application/ files as well though might be binary
            UniversalDetector detector = ENCODING_DETECTOR.get();
            detector.reset();
            detector.handleData(content, 0, Math.min(content.length, 16 * 1024));
            detector.dataEnd();
            String detectedCharset = detector.getDetectedCharset();
            Charset charset = UTF_8;
            if (detectedCharset != null) {
                item.setCharset(detectedCharset);
                charset = Charset.forName(detectedCharset);
            }
            CharBuffer charBuffer = charset.decode(ByteBuffer.wrap(content));
            String lineSeparator = detectLineSeparator(charBuffer);
            item.setEol(Objects.toString(lineSeparator, "unknown"));
        }
    }

    // TODO add support for .gitattributes to statically configure file type before falling back to probe based content
    // checks
    private static boolean isText(String contentType) {
        return Strings.CS.startsWith(contentType, "text/")
                || Strings.CS.containsAny(contentType, "+json", "+xml") // common mime type suffixes
                || Strings.CS.equalsAny(
                        contentType, // some common text types
                        "application/json",
                        "application/rtf",
                        "application/x-sh",
                        "application/xml",
                        "application/javascript",
                        "application/sql");
    }

    private static boolean isBinary(String contentType) {
        return Strings.CS.startsWithAny(contentType, "image/", "audio/", "video/", "font/")
                || Strings.CS.containsAny(contentType, "+zip", "+gzip")
                || Strings.CS.equalsAny(
                        contentType,
                        "application/octet-stream",
                        "application/java-archive",
                        "application/x-bzip",
                        "application/x-bzip2",
                        "application/zip",
                        "application/gzip",
                        "application/x-tar",
                        "application/msword",
                        "application/vnd.ms-excel",
                        "application/vnd.ms-powerpoint",
                        "application/pdf");
    }

    public static DigestItem dependency(HashChecksum checksum, String key, String hash) {
        return item("dependency", key, checksum.update(hash));
    }

    public static DigestItem pluginDependency(HashChecksum checksum, String key, String hash) {
        return item("pluginDependency", key, checksum.update(hash));
    }

    /**
     * Records only the name and the hash: the value may be private, and the build info can be shared.
     */
    public static DigestItem filteredProperty(HashChecksum checksum, String name, String value) {
        return item("filteredProperty", name, checksum.update((name + '\0' + value).getBytes(UTF_8)));
    }

    /**
     * Gives the path of a file relative to the project, with the same separators on every system.
     */
    public static String normalize(Path basedirPath, Path file) {
        return FilenameUtils.separatorsToUnix(relativize(basedirPath, file).toString());
    }

    private static Path relativize(Path basedirPath, Path file) {
        try {
            return basedirPath.relativize(file);
        } catch (Exception ignore) {
            return file;
        }
    }

    private static DigestItem item(String type, String reference, String hash) {
        final DigestItem item = new DigestItem();
        item.setType(type);
        item.setValue(reference);
        item.setHash(hash);
        return item;
    }

    private DigestUtils() {}

    public static String detectLineSeparator(CharSequence text) {
        // first line break only
        int index = StringUtils.indexOfAny(text, "\n\r");
        if (index == -1 || index >= text.length()) {
            return null;
        }
        char ch = text.charAt(index);
        if (ch == '\r') {
            return index + 1 < text.length() && text.charAt(index + 1) == '\n' ? "CRLF" : "CR";
        }
        return ch == '\n' ? "LF" : null;
    }
}
