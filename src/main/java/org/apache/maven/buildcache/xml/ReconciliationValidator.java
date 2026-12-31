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

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.apache.maven.buildcache.xml.PluginParameterDefinition.GoalParameterDefinition;
import org.apache.maven.buildcache.xml.config.GoalReconciliation;
import org.apache.maven.buildcache.xml.config.TrackedProperty;
import org.apache.maven.model.Plugin;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Checks the parameters that a user's {@code <reconcile>} configuration tracks against the plugin parameter definitions.
 * The configuration of a goal is looked up several times per execution, so an instance reports each warning only once.
 */
class ReconciliationValidator {

    private static final Logger LOGGER = LoggerFactory.getLogger(ReconciliationValidator.class);

    private final PluginParameterLoader parameterLoader;

    /**
     * The warnings that were already returned. Modules can be built in parallel, so the set is thread-safe.
     */
    private final Set<String> reportedWarnings = ConcurrentHashMap.newKeySet();

    ReconciliationValidator(PluginParameterLoader parameterLoader) {
        this.parameterLoader = parameterLoader;
    }

    /**
     * Returns the problems found in the tracked parameters of a plugin goal, except those that an earlier call returned.
     * A plugin or goal without a parameter definition is supported and cannot be checked, so it is not a problem.
     *
     * @param config the user's configuration of the goal
     * @param plugin the plugin that is executed
     * @return the warnings to log, or an empty list if there are no new ones
     */
    List<String> findNewWarnings(GoalReconciliation config, Plugin plugin) {
        String artifactId = config.getArtifactId();
        String goal = config.getGoal();
        String pluginVersion = plugin.getVersion();

        PluginParameterDefinition pluginDefinition =
                parameterLoader.load(plugin.getGroupId(), artifactId, pluginVersion);
        GoalParameterDefinition goalDefinition = pluginDefinition != null ? pluginDefinition.getGoal(goal) : null;
        if (goalDefinition == null) {
            LOGGER.debug(
                    "No parameter definition found for {}:{} version {}. Its reconciliation config is not validated.",
                    artifactId,
                    goal,
                    pluginVersion);
            return Collections.emptyList();
        }

        String goalDescription = artifactId + ":" + goal + " version " + pluginVersion;
        List<String> newWarnings = new ArrayList<>();
        for (TrackedProperty property : config.getReconciles()) {
            if (property.getExpression() != null) {
                // The value comes from the expression, so the name is only a label and need not match a parameter.
                continue;
            }
            String warning = findProblem(property.getPropertyName(), goalDefinition, goalDescription);
            if (warning != null && reportedWarnings.add(warning)) {
                newWarnings.add(warning);
            }
        }
        return newWarnings;
    }

    private static String findProblem(
            String propertyName, GoalParameterDefinition goalDefinition, String goalDescription) {
        if (!goalDefinition.hasParameter(propertyName)) {
            return "Unknown parameter '" + propertyName + "' in reconciliation config for " + goalDescription
                    + ". This may indicate a plugin version mismatch or renamed parameter. "
                    + "Consider updating parameter definition or removing from reconciliation.";
        }
        if (!goalDefinition.getParameter(propertyName).isCacheKey()) {
            return "Parameter '" + propertyName + "' in reconciliation config for " + goalDescription
                    + " is not marked as a cache key in the parameter definition, so it is not tracked by default. "
                    + "Tracking it may cause unnecessary cache misses.";
        }
        return null;
    }
}
