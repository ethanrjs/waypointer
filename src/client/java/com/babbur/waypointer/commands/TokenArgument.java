package com.babbur.waypointer.commands;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import net.minecraft.network.chat.Component;

import java.util.Collection;
import java.util.List;
import java.util.function.Predicate;

/**
 * One space-free word or a quoted string, so waypoint labels can be IDs like {@code @mod1#15} and
 * colours can start with {@code #}. {@link #routeReference} takes only what cannot be a mistyped
 * subcommand: a route ID, a route number, a quoted name or the exact name of an existing route.
 */
final class TokenArgument implements ArgumentType<String> {

    private static final Collection<String> TOKEN_EXAMPLES = List.of("3", "2.1", "@mod1#15", "#4FE05A");
    private static final Collection<String> ROUTE_EXAMPLES = List.of("@mod1", "2", "\"Ruby route\"");
    private static final SimpleCommandExceptionType NOT_A_ROUTE = new SimpleCommandExceptionType(
            Component.translatable("waypointer.command.error.route_reference_expected"));

    private final boolean routeReference;
    private final Predicate<String> isRouteName;

    private TokenArgument(boolean routeReference, Predicate<String> isRouteName) {
        this.routeReference = routeReference;
        this.isRouteName = isRouteName;
    }

    static TokenArgument token() {
        return new TokenArgument(false, word -> false);
    }

    /** {@code isRouteName} lets a bare one-word route name through, as it did before. */
    static TokenArgument routeReference(Predicate<String> isRouteName) {
        return new TokenArgument(true, isRouteName);
    }

    @Override
    public String parse(StringReader reader) throws CommandSyntaxException {
        if (reader.canRead() && reader.peek() == '"') return reader.readQuotedString();
        int start = reader.getCursor();
        while (reader.canRead() && !Character.isWhitespace(reader.peek())) reader.skip();
        String word = reader.getString().substring(start, reader.getCursor());
        if (word.isEmpty()) {
            throw CommandSyntaxException.BUILT_IN_EXCEPTIONS.dispatcherUnknownArgument().createWithContext(reader);
        }
        if (routeReference && !isRouteReference(word) && !isRouteName.test(word)) {
            reader.setCursor(start);
            throw NOT_A_ROUTE.createWithContext(reader);
        }
        return word;
    }

    static boolean isRouteReference(String word) {
        return word.startsWith("@") || !word.isEmpty() && word.chars().allMatch(Character::isDigit);
    }

    @Override
    public Collection<String> getExamples() {
        return routeReference ? ROUTE_EXAMPLES : TOKEN_EXAMPLES;
    }
}
