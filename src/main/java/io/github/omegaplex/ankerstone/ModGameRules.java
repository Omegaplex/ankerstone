package io.github.omegaplex.ankerstone;

import net.fabricmc.fabric.api.gamerule.v1.GameRuleBuilder;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.gamerules.GameRule;
import net.minecraft.world.level.gamerules.GameRuleCategory;

public final class ModGameRules {
    public static final GameRule<Boolean> CONTAINMENT_BREACH = GameRuleBuilder.forBoolean(true)
            .category(GameRuleCategory.MISC)
            .buildAndRegister(Identifier.fromNamespaceAndPath(
                    Ankerstone.MOD_ID, "containment_breach"));

    private ModGameRules() {
    }

    public static void initialize() {
    }
}
