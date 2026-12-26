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
package org.apache.maven.buildcache.its.remote;

import java.nio.file.Path;
import java.nio.file.Paths;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.apache.maven.buildcache.its.MavenSetup;
import org.apache.maven.buildcache.its.ReferenceProjectBootstrap;
import org.apache.maven.it.VerificationException;
import org.apache.maven.it.Verifier;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.notFound;
import static com.github.tomakehurst.wiremock.client.WireMock.ok;
import static com.github.tomakehurst.wiremock.client.WireMock.put;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies that {@code maven.build.cache.remote.save.final} protects the entry of the output zone, and only that one.
 */
@ResourceLock(Resources.SYSTEM_PROPERTIES)
class ZonesSaveFinalRemoteTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    @BeforeAll
    static void setUpMaven() throws Exception {
        MavenSetup.configureMavenHome();
    }

    @Test
    void finalEntryOnlyProtectsItsOwnZone() throws Exception {
        wm.stubFor(get(anyUrl()).willReturn(notFound()));
        wm.stubFor(put(anyUrl()).willReturn(ok()));

        Path p01 = Paths.get("src/test/projects/reference-test-projects/p01-superpom-minimal")
                .toAbsolutePath();
        Verifier verifier = ReferenceProjectBootstrap.prepareProject(p01, "ZonesSaveFinalRemoteTest");
        verifier.setAutoclean(false);
        verifier.setSystemProperty(
                "maven.build.cache.remote.url",
                "http://localhost:" + wm.getRuntimeInfo().getHttpPort());
        verifier.setSystemProperty("maven.build.cache.remote.save.enabled", "true");
        verifier.setSystemProperty("maven.build.cache.remote.save.final", "true");
        verifier.setSystemProperty("aether.transport.http.supportWebDav", "true"); // Maven 3.10+
        verifier.setSystemProperty("aether.connector.http.supportWebDav", "true"); // Maven 3.9

        build(verifier, "compile", "compile", "compile");
        assertEquals(1, countBuildInfoUploads("compile"));

        // Starts from the final entry of the "compile" zone
        build(verifier, "verify", "tests,compile", "tests");
        assertEquals(1, countBuildInfoUploads("tests"));

        // Rebuilds what the "tests" zone, which it doesn't read, already holds as final
        build(verifier, "verify", "compile", "tests");
        assertEquals(1, countBuildInfoUploads("tests"));
    }

    private static void build(Verifier verifier, String phase, String inputZones, String outputZone)
            throws VerificationException {
        verifier.setSystemProperty("maven.build.cache.inputZones", inputZones);
        verifier.setSystemProperty("maven.build.cache.outputZone", outputZone);
        verifier.executeGoal(phase);
        verifier.verifyErrorFreeLog();
    }

    private static long countBuildInfoUploads(String zone) {
        return wm.getAllServeEvents().stream()
                .filter(event -> "PUT".equals(event.getRequest().getMethod().getName()))
                .filter(event -> event.getRequest().getUrl().endsWith("@" + zone + "/buildinfo.xml"))
                .count();
    }
}
