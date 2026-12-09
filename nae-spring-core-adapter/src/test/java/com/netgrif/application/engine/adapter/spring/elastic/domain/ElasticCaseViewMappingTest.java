package com.netgrif.application.engine.adapter.spring.elastic.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.elasticsearch.annotations.Field;
import org.springframework.data.elasticsearch.annotations.FieldType;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class ElasticCaseViewMappingTest {

    @ParameterizedTest
    @ValueSource(strings = {"getViewRoles", "getViewActorRefs", "getViewActors", "getNegativeViewRoles", "getNegativeViewActors"})
    void viewPermissionFieldsOfCaseAreMappedAsKeyword(String getterName) throws NoSuchMethodException {
        Field field = ElasticCase.class.getMethod(getterName).getAnnotation(Field.class);

        assertNotNull(field, getterName + " must declare @Field");
        assertEquals(FieldType.Keyword, field.type(), getterName);
    }

    @Test
    void caseViewActorsMappingMatchesTaskViewActorsMapping() throws NoSuchMethodException {
        assertEquals(
                ElasticTask.class.getMethod("getViewActors").getAnnotation(Field.class).type(),
                ElasticCase.class.getMethod("getViewActors").getAnnotation(Field.class).type());
    }
}
