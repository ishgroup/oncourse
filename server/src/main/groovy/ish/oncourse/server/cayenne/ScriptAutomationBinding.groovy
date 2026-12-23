/*
 * Copyright ish group pty ltd 2020.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU Affero General Public License version 3 as published by the Free Software Foundation.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY;
 * without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the GNU Affero General Public License for more details.
 */

package ish.oncourse.server.cayenne

import ish.oncourse.server.assistant.AssistantScriptGuard
import ish.oncourse.server.cayenne.glue._ScriptAutomationBinding
import org.apache.cayenne.validation.BeanValidationFailure
import org.apache.cayenne.validation.ValidationResult

class ScriptAutomationBinding extends _ScriptAutomationBinding {

    /**
     * An automation the onCourse Assistant drafted has no options or variables (SST-264), also when they are saved
     * on their own, e.g. from its configs: see {@link AssistantScriptGuard}.
     */
    @Override
    void validateForSave(ValidationResult validationResult) {
        super.validateForSave(validationResult)
        Script script = relatedObject
        if (script != null && AssistantScriptGuard.isAssistantScript(script.keyCode)) {
            validationResult.addFailure(new BeanValidationFailure(this, NAME.getName(), AssistantScriptGuard.HAS_BINDINGS))
        }
    }

    @Override
    void setAutomation(AutomationTrait automation) {
        super.setRelatedObject(automation as Script)
    }
}
