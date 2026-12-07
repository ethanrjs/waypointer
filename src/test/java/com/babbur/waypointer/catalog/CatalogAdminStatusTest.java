package com.babbur.waypointer.catalog;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CatalogAdminStatusTest {

    @Test
    void onlyAnExplicitTrueMakesAnAdministrator() {
        assertTrue(CatalogJson.parseAdminStatus("{\"admin\":true}"));
        assertFalse(CatalogJson.parseAdminStatus("{\"admin\":false}"));
        assertFalse(CatalogJson.parseAdminStatus("{\"admin\":\"true\"}"));
        assertFalse(CatalogJson.parseAdminStatus("{}"));
        assertFalse(CatalogJson.parseAdminStatus("not json"));
        assertFalse(CatalogJson.parseAdminStatus("[true]"));
    }
}
