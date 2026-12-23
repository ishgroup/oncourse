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

package ish.oncourse.server.api.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import com.fasterxml.jackson.dataformat.yaml.YAMLGenerator;
import ish.oncourse.server.api.dao.AutomationDao;
import ish.oncourse.server.api.function.BindingFunctions;
import ish.oncourse.server.api.traits.AutomationDTOTrait;
import ish.oncourse.server.api.v1.model.AutomationStatusDTO;
import ish.oncourse.server.api.v1.model.ScriptStatisticDTO;
import ish.oncourse.server.api.validation.EntityValidator;
import ish.oncourse.server.cayenne.Audit;
import ish.oncourse.server.cayenne.AutomationTrait;
import ish.oncourse.server.configs.AutomationModel;
import ish.oncourse.server.upgrades.BindingUtils;
import ish.oncourse.server.upgrades.DataPopulationUtils;
import ish.oncourse.types.AuditAction;
import org.apache.cayenne.ObjectContext;
import org.apache.cayenne.query.ObjectSelect;
import org.apache.cayenne.query.SortOrder;
import org.apache.commons.lang.StringEscapeUtils;
import org.yaml.snakeyaml.Yaml;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.stream.Collectors;

import static ish.oncourse.common.ResourceProperty.OPTIONS;
import static ish.oncourse.common.ResourceProperty.VARIABLES;
import static ish.oncourse.server.api.servlet.ApiFilter.validateOnly;
import static ish.oncourse.server.api.v1.function.export.ExportFunctions.DEFAULT_TEMPLATE_PREFIX;
import static org.apache.commons.lang3.StringUtils.trimToNull;
import static org.apache.http.util.TextUtils.isBlank;

abstract class AutomationApiService<T extends AutomationDTOTrait , K extends AutomationTrait, M extends AutomationDao<K>> extends EntityApiService<T,K,M> {


    protected abstract T createDto();

    protected abstract BiConsumer<K, Map<String, Object>> getFillPropertiesFunction();

    protected abstract AutomationModel getConfigsModelOf(K entity);

    @Override
    public T toRestModel(K cayenneModel)  {
        var automationDto =  createDto();

        automationDto.setId(cayenneModel.getId());
        automationDto.setName(cayenneModel.getName());
        automationDto.setKeyCode(cayenneModel.getKeyCode());
        automationDto.setEntity(cayenneModel.getEntity());
        automationDto.setBody(cayenneModel.getBody());
        automationDto.setStatus(AutomationStatusDTO.values()[0].fromDbType(cayenneModel.getAutomationStatus()));
        automationDto.setCreatedOnDate(cayenneModel.getCreatedOn());
        automationDto.setModifiedOnDate(cayenneModel.getModifiedOn());
        automationDto.setDescription(cayenneModel.getDescription());
        automationDto.setShortDescription(cayenneModel.getShortDescription());
        automationDto.setCategory(cayenneModel.getCategory());
        automationDto.setAutomationTags(cayenneModel.getAutomationTags());
        BindingFunctions.populateAutomationBindings(automationDto, cayenneModel);

        return automationDto;
    }

    public K toCayenneModel(T dto, K cayenneModel) {
        cayenneModel.setName(trimToNull(dto.getName()));
        cayenneModel.setKeyCode(trimToNull(dto.getKeyCode()));
        cayenneModel.setEntity(trimToNull(dto.getEntity()));
        cayenneModel.setBody(trimToNull(dto.getBody()));
        cayenneModel.setAutomationStatus(dto.getStatus().getDbType());
        cayenneModel.setDescription(dto.getDescription());
        cayenneModel.setShortDescription(dto.getShortDescription());
        cayenneModel.setCategory(dto.getCategory());
        cayenneModel.setAutomationTags(dto.getAutomationTags());
        BindingFunctions.updateAutomationBindings(cayenneModel, dto);
        return cayenneModel;
    }

    @Override
    public void validateModelBeforeSave(T dto, ObjectContext context, Long id) {
        validateModelBeforeSave(dto, context, id, true, true);
    }

    public void validateModelBeforeSave(T dto, ObjectContext context, Long id, boolean isEntityMandatory, boolean isBodyMandatory) {
        K automation = null;

        if (id != null) {
            automation =  entityDao.getById(context, id);
        }

        if (automation != null && automation.getKeyCode() != null) {
            if (automation.getKeyCode().startsWith(DEFAULT_TEMPLATE_PREFIX)) {
                EntityValidator.throwClientErrorException(id, "id", "This is a internal template which cannot be edited.");
            } else if (!automation.getKeyCode().equals(dto.getKeyCode())) {
                EntityValidator.throwClientErrorException(id, "keyCode", "Key code is read only");
            }
        }

        if (isBlank(dto.getName())) {
            EntityValidator.throwClientErrorException(id, "name", "Name is required.");
        } else if (trimToNull(dto.getName()).length() > 100) {
            EntityValidator.throwClientErrorException(id, "name", "Name cannot be more than 100 chars.");
        } else if (dto.getName().contains("\"")) {
            EntityValidator.throwClientErrorException(id, "name", "Name cannot contain quotation marks.");
        } else {
            // Use ObjectSelect.select() instead of ObjectSelect.selectOne() (as in .getByKeyCode()), because there can currently be 2 or more duplicate names and ObjectSelect.selectOne() throw CayenneRuntimeException "Expected zero or one object, instead query matched: N".
            List<K> duplicates = entityDao.getByName(context, trimToNull(dto.getName()));
            if (duplicates.size() > 1) {
                EntityValidator.throwClientErrorException(id, "name", "Name must be unique.");
            }
            if (duplicates.size() == 1 && !duplicates.get(0).getId().equals(id)) {
                EntityValidator.throwClientErrorException(id, "name", "Name must be unique.");
            }
        }
        if (isBlank(dto.getKeyCode())) {
            EntityValidator.throwClientErrorException(id, "keyCode", "keyCode is required.");
        } else if (trimToNull(dto.getKeyCode()).length() > 80) {
            EntityValidator.throwClientErrorException(id, "keyCode", "keyCode cannot be more than 80 chars.");
        } else if (trimToNull(dto.getKeyCode()).startsWith(DEFAULT_TEMPLATE_PREFIX)) {
            EntityValidator.throwClientErrorException(id, "keyCode", "User template code must not start with " + DEFAULT_TEMPLATE_PREFIX);
        } else {
            AutomationTrait duplicate = entityDao.getByKeyCode(context, trimToNull(dto.getKeyCode()));
            if (duplicate != null && !duplicate.getId().equals(id)) {
                EntityValidator.throwClientErrorException(id, "keyCode", "Code must be unique.");
            }
        }
        if (isEntityMandatory) {
            if (isBlank(dto.getEntity())) {
                EntityValidator.throwClientErrorException(id, "entity", "Entity is required.");
            } else if (trimToNull(dto.getEntity()).length() > 40) {
                EntityValidator.throwClientErrorException(id, "entity", "Entity cannot be more than 40 chars.");
            }
        }
        if (isBodyMandatory) {
            if (isBlank(dto.getBody())) {
                EntityValidator.throwClientErrorException(id, "body", "Body is required.");
            }
        }
        BindingFunctions.validate(dto, validator);
    }

    @Override
    public void validateModelBeforeRemove(K cayenneModel) {
        if (cayenneModel.getKeyCode() != null && cayenneModel.getKeyCode().startsWith(DEFAULT_TEMPLATE_PREFIX)) {
            EntityValidator.throwClientErrorException(cayenneModel.getId(), "id", "Template provided by ish cannot be deleted.");
        }
    }

    public K updateInternal(T dto) {
        ObjectContext context = cayenneService.getNewContext();
        var entity = getEntityAndValidateExistence(context, dto.getId());
        entity.setAutomationStatus(dto.getStatus().getDbType());
        BindingFunctions.updateBuiltInOptions(entity, dto.getOptions());
        return entity;
    }

    public void updateConfigs(Long id, String configs){
        ObjectContext context = cayenneService.getNewContext();
        var entity = getEntityAndValidateExistence(context, id);

        var resourceAsStream = new ByteArrayInputStream(configs.getBytes());
        Yaml yaml = new Yaml();
        var loaded = yaml.load(resourceAsStream);
        var props = (Map<String, Object>) loaded;

        var propertiesFilling = getFillPropertiesFunction();
        propertiesFilling.accept(entity, props);
        // the fields are committed before the options and variables: check the whole upload first, so a refused one
        // saves nothing
        validateConfigs(entity, props);
        context.commitChanges();

        BindingUtils.updateOptions(context, DataPopulationUtils.get(props, OPTIONS, List.class), entity, entity.getAutomationBindingClass());
        BindingUtils.updateVariables(context, DataPopulationUtils.get(props, VARIABLES, List.class), entity, entity.getAutomationBindingClass());
    }

    /**
     * Checks an uploaded configs before any of it is saved, with the fields already set on the entity.
     *
     * @param props the configs as loaded, with their options and variables
     */
    protected void validateConfigs(K entity, Map<String, Object> props) {
    }

    public String getConfigs(Long id){
        ObjectContext context = cayenneService.getNewContext();
        var entity = getEntityAndValidateExistence(context, id);
        var mapper = new ObjectMapper(new YAMLFactory().disable(YAMLGenerator.Feature.WRITE_DOC_START_MARKER)
                .enable(YAMLGenerator.Feature.MINIMIZE_QUOTES));
        mapper.configure(SerializationFeature.FAIL_ON_EMPTY_BEANS, false);
        var mapObject = getConfigsModelOf(entity);
        var outputStream = new ByteArrayOutputStream();
        try {
            mapper.writeValue(outputStream, mapObject);
        } catch (IOException e) {
            EntityValidator.throwClientErrorException("configs", "Error with writing configs; contact ish support");
        }
        return outputStream.toString();
    }

    public List<T> getAutomationFor(String entityName){
        return getAutomationFor(entityName, this::toRestModel);
    }

    public List<T> getAutomationFor(String entityName, Function<K, T> toRestFunction) {
        return entityDao.getForEntity(entityName, cayenneService.getNewContext()).stream().map(toRestFunction).collect(Collectors.toList());
    }

    public Map<String, Object> getVariablesMap(Map<String, String> variables, K template) {
       return getVariablesMap(variables, template, false);
    }

    public Map<String, Object> getVariablesMap(Map<String, String> variables, K template, boolean html ) {

        Map<String, Object> newVariables = new HashMap<>();
        if (template.getVariables().size() != variables.size()) {
            EntityValidator.throwClientErrorException("variables", "Variables list is wrong");
        }

        template.getVariables().forEach(var -> {
                String value = variables.get(var.getName());
                Object objValue = var.parseValue(value);
                if (objValue != null || validateOnly.get()) {

                    if (html && objValue instanceof String){
                        String valueString  = (String) objValue;
                        valueString = StringEscapeUtils.escapeHtml(valueString).replaceAll("\\r|\\n", "<br/>");
                        newVariables.put(var.getName(), valueString);
                    } else {
                        newVariables.put(var.getName(), objValue);
                    }
                } else {
                    EntityValidator.throwClientErrorException(null, String.format("%s value is not valid for %s variable", value, var.getName()));
                }
        });

        return newVariables;
    }
}
