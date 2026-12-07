package com.babbur.waypointer;

import net.fabricmc.api.ModInitializer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class Waypointer implements ModInitializer {

    public static final String MOD_ID = "waypointer";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    @Override
    public void onInitialize() {
        LOGGER.info("Waypointer loading (common init)");
    }
}
