package dev.canopii.kingdomnpcs.npc;

/**
 * NPC appearance.
 *
 * <p>STEVE and ALEX carry no texture: the client draws its built-in default skin chosen from the
 * profile UUID, so the NPC gets a UUID that maps to that default (see {@link DefaultSkins}). Every
 * other skin is a Mojang-signed texture; clients refuse unsigned textures for other players.</p>
 *
 * @param type      STEVE, ALEX or TEXTURE
 * @param source    where a TEXTURE came from (e.g. {@code kdis:knight}, {@code player:Notch}, {@code recording:intro})
 * @param value     base64 textures property, for TEXTURE
 * @param signature Mojang signature, for TEXTURE
 */
public record NpcSkin(Type type, String source, String value, String signature) {

    public static final NpcSkin STEVE = new NpcSkin(Type.STEVE, "steve", null, null);
    public static final NpcSkin ALEX = new NpcSkin(Type.ALEX, "alex", null, null);

    public static NpcSkin texture(String source, String value, String signature) {
        return new NpcSkin(Type.TEXTURE, source, value, signature);
    }

    /** One of the client's built-in default skins (0..17), chosen by the profile UUID. */
    public static NpcSkin defaultSkin(int index) {
        if (index < 0 || index >= DefaultSkins.SKIN_COUNT) {
            throw new IllegalArgumentException("Default skin number must be 0.." + (DefaultSkins.SKIN_COUNT - 1));
        }
        return new NpcSkin(Type.DEFAULT, "default:" + index, null, null);
    }

    /** Index of a DEFAULT skin. */
    public int defaultIndex() {
        if (type == Type.STEVE) {
            return DefaultSkins.STEVE_INDEX;
        }
        if (type == Type.ALEX) {
            return DefaultSkins.ALEX_INDEX;
        }
        try {
            return Integer.parseInt(source.substring(source.indexOf(':') + 1));
        } catch (RuntimeException e) {
            return DefaultSkins.STEVE_INDEX;
        }
    }

    public boolean hasTexture() {
        return type == Type.TEXTURE && value != null;
    }

    public enum Type {
        STEVE,
        ALEX,
        /** A built-in default skin picked by index (crowds use these for variety). */
        DEFAULT,
        TEXTURE
    }
}
