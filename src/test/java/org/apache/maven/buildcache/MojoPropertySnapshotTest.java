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
package org.apache.maven.buildcache;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Properties;

import org.apache.maven.buildcache.xml.CacheConfig;
import org.apache.maven.buildcache.xml.DtoUtils;
import org.apache.maven.buildcache.xml.build.CompletedExecution;
import org.apache.maven.buildcache.xml.config.TrackedProperty;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.execution.MojoExecutionEvent;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecution;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.descriptor.MojoDescriptor;
import org.apache.maven.plugin.descriptor.Parameter;
import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MojoPropertySnapshotTest {

    @Test
    void capturesConfiguredArgumentsBeforeTheMojoMutatesThem() throws MojoExecutionException {
        ArgsMojo mojo = new ArgsMojo(new ArrayList<>(Arrays.asList("-Werror", "--module-version", "1.0")));
        CompletedExecution snapshot = capture(mojo, "compilerArgs", tracked("compilerArgs"));

        mojo.compilerArgs.add("--patch-module");

        assertEquals("[-Werror, --module-version, 1.0]", DtoUtils.findPropertyValue("compilerArgs", snapshot));
    }

    @Test
    void emptyArgumentsHaveTheSameRepresentationAsCacheComparison() throws MojoExecutionException {
        ArgsMojo mojo = new ArgsMojo(new ArrayList<>());
        CompletedExecution snapshot = capture(mojo, "compilerArgs", tracked("compilerArgs"));

        assertEquals(
                CacheUtils.normalizeValue(mojo.compilerArgs, new File(".").toPath()),
                DtoUtils.findPropertyValue("compilerArgs", snapshot));
    }

    @Test
    void trackedParameterWithoutFieldOrGetterFailsTheBuild() {
        ArgsMojo mojo = new ArgsMojo(new ArrayList<>());

        MojoExecutionException failure = assertThrows(
                MojoExecutionException.class, () -> capture(mojo, "missingParameter", tracked("missingParameter")));

        assertTrue(failure.getMessage().contains("'missingParameter'"), failure.getMessage());
        assertTrue(
                failure.getMessage().contains(MojoPropertySnapshot.UNREADABLE_TRACKED_PARAMETER_DOCUMENTATION),
                failure.getMessage());
    }

    @Test
    void trackedParameterWithExpressionDoesNotNeedFieldOrGetter() throws MojoExecutionException {
        ArgsMojo mojo = new ArgsMojo(new ArrayList<>());
        List<TrackedProperty> trackedProperties = tracked("missingParameter");
        trackedProperties.get(0).setExpression("constant");

        CompletedExecution snapshot = capture(mojo, "missingParameter", trackedProperties);

        assertEquals("constant", DtoUtils.findPropertyValue("missingParameter", snapshot));
    }

    @Test
    void untrackedParameterWithoutFieldOrGetterIsLeftOutOfTheSnapshot() throws MojoExecutionException {
        ArgsMojo mojo = new ArgsMojo(new ArrayList<>());

        CompletedExecution snapshot = capture(mojo, "missingParameter", Collections.emptyList());

        assertNull(DtoUtils.findPropertyValue("missingParameter", snapshot));
    }

    private static List<TrackedProperty> tracked(String propertyName) {
        TrackedProperty tracked = new TrackedProperty();
        tracked.setPropertyName(propertyName);
        return new ArrayList<>(Collections.singletonList(tracked));
    }

    private CompletedExecution capture(ArgsMojo mojo, String parameterName, List<TrackedProperty> trackedProperties)
            throws MojoExecutionException {
        MojoExecution execution = mock(MojoExecution.class);
        MojoDescriptor descriptor = mock(MojoDescriptor.class);
        Parameter parameter = mock(Parameter.class);
        MavenProject project = mock(MavenProject.class);
        MojoExecutionEvent event = mock(MojoExecutionEvent.class);
        CacheConfig config = mock(CacheConfig.class);

        when(execution.getMojoDescriptor()).thenReturn(descriptor);
        when(descriptor.getParameters()).thenReturn(Collections.singletonList(parameter));
        when(parameter.isEditable()).thenReturn(true);
        when(parameter.getName()).thenReturn(parameterName);
        when(event.getExecution()).thenReturn(execution);
        when(event.getMojo()).thenReturn(mojo);
        when(event.getProject()).thenReturn(project);
        MavenSession session = mock(MavenSession.class);
        // Maven's expression evaluator copies these properties when the snapshot evaluates an expression.
        when(session.getSystemProperties()).thenReturn(new Properties());
        when(session.getUserProperties()).thenReturn(new Properties());
        when(event.getSession()).thenReturn(session);
        when(project.getBasedir()).thenReturn(new File("."));
        // Logging every property makes an untracked parameter reach the field-or-getter lookup.
        when(config.isLogAllProperties(execution)).thenReturn(true);
        when(config.getTrackedProperties(execution)).thenReturn(trackedProperties);
        when(config.getNologProperties(execution)).thenReturn(Collections.emptyList());
        when(config.getLoggedProperties(execution)).thenReturn(Collections.emptyList());
        return MojoPropertySnapshot.capture(config, event);
    }

    private static final class ArgsMojo extends AbstractMojo {
        private final List<String> compilerArgs;

        private ArgsMojo(List<String> compilerArgs) {
            this.compilerArgs = compilerArgs;
        }

        @Override
        public void execute() {}
    }
}
