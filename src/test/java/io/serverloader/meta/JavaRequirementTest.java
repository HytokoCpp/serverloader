package io.serverloader.meta;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class JavaRequirementTest {

    @Test
    void mapsMinecraftVersionsToJava() {
        assertEquals(8, JavaRequirement.forMinecraft("1.16.5"));
        assertEquals(16, JavaRequirement.forMinecraft("1.17.1"));
        assertEquals(17, JavaRequirement.forMinecraft("1.20.4"));
        assertEquals(21, JavaRequirement.forMinecraft("1.20.5"));
        assertEquals(21, JavaRequirement.forMinecraft("1.21.11"));
        assertEquals(25, JavaRequirement.forMinecraft("26.4"));
    }

    @Test
    void velocityUsesOwnTable() {
        assertEquals(17, JavaRequirement.forVelocity("3.4.0"));
        assertEquals(25, JavaRequirement.forVelocity("4.4.1"));
    }
}
