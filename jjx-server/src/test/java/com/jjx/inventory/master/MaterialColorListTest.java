package com.jjx.inventory.master;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MaterialColorListTest {
    private static final List<MaterialMasterCatalog.DictionaryOption> OPTIONS = List.of(
            new MaterialMasterCatalog.DictionaryOption("RED", "红"),
            new MaterialMasterCatalog.DictionaryOption("YELLOW_GREEN", "黄绿"),
            new MaterialMasterCatalog.DictionaryOption("RED_YELLOW_GREEN", "红+黄绿"));

    @Test
    void storesTextListAsJsonAndJoinsDisplayWithPlus() {
        List<String> labels = MaterialColorList.resolveInput("红+黄绿", OPTIONS);
        assertEquals(List.of("红", "黄绿"), labels);
        assertEquals("[\"红\",\"黄绿\"]", MaterialColorList.write(labels));
        assertEquals("红+黄绿", MaterialColorList.display("[\"红\",\"黄绿\"]", OPTIONS));
    }

    @Test
    void inputSupportsJsonAndSeparatorsWhileStoredLegacyLabelIsNotSplit() {
        assertEquals(List.of("红", "黄绿"),
                MaterialColorList.resolveInput("[\"YELLOW_GREEN\",\"RED\"]", OPTIONS));
        assertEquals(List.of("红", "黄绿"),
                MaterialColorList.resolveInput("红,黄绿", OPTIONS));
        assertEquals(List.of("红+黄绿"), MaterialColorList.parseStored("红+黄绿"));
        assertEquals(List.of("红+黄绿"), MaterialColorList.resolveStored("RED_YELLOW_GREEN", OPTIONS));
    }

    @Test
    void dictionaryCodeConvertsToLabelAndCanonicalComparesJsonAndSingleValue() {
        assertEquals(List.of("红"), MaterialColorList.resolveInput("RED", OPTIONS));
        assertEquals("红", MaterialColorList.display("RED", OPTIONS));
        assertEquals("[\"红\"]", MaterialColorList.canonical("红"));
        assertEquals("[\"红\"]", MaterialColorList.canonical("[\"红\"]"));
    }
}
