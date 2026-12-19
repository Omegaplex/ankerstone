package io.github.omegaplex.ankerstone;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.ParseContext;

final class CommandTestSupport {
    private CommandTestSupport() {
    }

    static int execute(String command, CommandSourceStack source)
            throws CommandSyntaxException {
        return source.getServer().getCommands().parseBox()
                .parse(command, ParseContext.of(source))
                .unpack()
                .executeAll(source, (context, success, result) -> {});
    }
}