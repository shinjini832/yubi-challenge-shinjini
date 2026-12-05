package com.bondengine;

import static org.assertj.core.api.Assertions.assertThat;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;

class PropertyTestEngineSmokeTest {

    @Property(tries = 10)
    void jqwikEngineExecutes(@ForAll int value) {
        assertThat((long) value + 0L).isEqualTo(value);
    }
}
