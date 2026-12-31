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
package org.apache.maven.buildcache.xml;

import java.util.Collections;
import java.util.List;

import org.apache.maven.buildcache.xml.config.GoalReconciliation;
import org.apache.maven.buildcache.xml.config.TrackedProperty;
import org.apache.maven.model.Plugin;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReconciliationValidatorTest {

    private final ReconciliationValidator validator = new ReconciliationValidator(new PluginParameterLoader());

    @Test
    void pluginWithoutDefinitionIsNotReported() {
        assertEquals(
                Collections.emptyList(),
                validator.findNewWarnings(
                        track("maven-surefire-plugin", "test", "skipTests", null),
                        plugin("maven-surefire-plugin", "3.5.4")));
    }

    @Test
    void goalWithoutDefinitionIsNotReported() {
        assertEquals(
                Collections.emptyList(),
                validator.findNewWarnings(
                        track("maven-compiler-plugin", "help", "detail", null), compilerPlugin("3.14.1")));
    }

    @Test
    void unknownParameterIsReportedOncePerPluginVersion() {
        GoalReconciliation config = track("maven-compiler-plugin", "compile", "relaese", null);

        List<String> warnings = validator.findNewWarnings(config, compilerPlugin("3.14.1"));
        assertEquals(1, warnings.size(), warnings.toString());
        assertTrue(warnings.get(0).startsWith("Unknown parameter 'relaese'"), warnings.get(0));

        assertEquals(Collections.emptyList(), validator.findNewWarnings(config, compilerPlugin("3.14.1")));
        assertEquals(
                1, validator.findNewWarnings(config, compilerPlugin("3.15.0")).size());
    }

    @Test
    void parameterThatIsNotACacheKeyIsReportedOnceWithItsEffect() {
        GoalReconciliation config = track("maven-compiler-plugin", "compile", "verbose", null);

        List<String> warnings = validator.findNewWarnings(config, compilerPlugin("3.14.1"));
        assertEquals(1, warnings.size(), warnings.toString());
        assertTrue(warnings.get(0).contains("may cause unnecessary cache misses"), warnings.get(0));
        // Tracking a parameter explicitly does make its changes invalidate the cache.
        assertFalse(warnings.get(0).contains("will not invalidate"), warnings.get(0));

        assertEquals(Collections.emptyList(), validator.findNewWarnings(config, compilerPlugin("3.14.1")));
    }

    @Test
    void propertyTrackedThroughAnExpressionNeedNotBeAPluginParameter() {
        assertEquals(
                Collections.emptyList(),
                validator.findNewWarnings(
                        track("maven-compiler-plugin", "compile", "project.groupId", "${project.groupId}"),
                        compilerPlugin("3.14.1")));
    }

    private static GoalReconciliation track(String artifactId, String goal, String propertyName, String expression) {
        TrackedProperty property = new TrackedProperty();
        property.setPropertyName(propertyName);
        property.setExpression(expression);

        GoalReconciliation config = new GoalReconciliation();
        config.setArtifactId(artifactId);
        config.setGoal(goal);
        config.addReconcile(property);
        return config;
    }

    private static Plugin compilerPlugin(String version) {
        return plugin("maven-compiler-plugin", version);
    }

    private static Plugin plugin(String artifactId, String version) {
        Plugin plugin = new Plugin();
        plugin.setGroupId("org.apache.maven.plugins");
        plugin.setArtifactId(artifactId);
        plugin.setVersion(version);
        return plugin;
    }
}
