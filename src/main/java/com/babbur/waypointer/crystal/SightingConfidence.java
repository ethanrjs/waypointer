package com.babbur.waypointer.crystal;

/**
 * How a structure location was learned. Declaration order is evidence strength (weakest first)
 * and the constant names are stored in {@code crystal_hollows.json}: append new kinds at the
 * right strength and never rename one.
 */
public enum SightingConfidence {
    ROUGH_AREA,
    SHARED_CHAT,
    SHARED_REMOTE,
    NPC_CHAT,
    COMPASS,
    ENTITY,
    MANUAL
}
