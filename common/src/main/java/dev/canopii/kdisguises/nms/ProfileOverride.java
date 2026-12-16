package dev.canopii.kdisguises.nms;

import dev.canopii.kdisguises.model.SkinTexture;

/**
 * What a viewer's client should be told about a player's profile.
 *
 * @param name            profile name to send (3-16 characters)
 * @param texture         textures property to send; only used when {@code replaceTextures} is true
 * @param replaceTextures true to replace the real textures with {@code texture} (null = no skin,
 *                        i.e. the default Steve/Alex skin); false to keep the real textures
 */
public record ProfileOverride(String name, SkinTexture texture, boolean replaceTextures) {
}
