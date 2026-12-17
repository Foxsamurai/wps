package wps;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

public class Waypoints implements ModInitializer {
    record Point(String dim, double x, double y, double z, float yaw, float pitch) {}

    private static final Gson GSON = new Gson();

    @Override
    public void onInitialize() {
        SuggestionProvider<CommandSourceStack> names = (ctx, builder) -> {
            try {
                for (String name : load(ctx.getSource()).keySet()) {
    if (name.toLowerCase().startsWith(builder.getRemainingLowerCase())) {
        builder.suggest(name);
    }
}
return builder.buildFuture();

            } catch (IOException e) {
                return builder.buildFuture();
            }
        };

        // No .requires(...) anywhere, so every player can use these.
        CommandRegistrationCallback.EVENT.register((dispatcher, access, env) -> dispatcher.register(
            Commands.literal("wps")
                .then(Commands.literal("add")
                    .then(Commands.argument("name", StringArgumentType.word())
                        .executes(this::add)))
                .then(Commands.literal("go")
                    .then(Commands.argument("name", StringArgumentType.word())
                        .suggests(names).executes(this::go)))
                .then(Commands.literal("remove")
                    .then(Commands.argument("name", StringArgumentType.word())
                        .suggests(names).executes(this::remove)))
                .then(Commands.literal("list").executes(this::list))
        ));
    }

    private static Path file(CommandSourceStack source) {
        return source.getServer().getWorldPath(LevelResource.ROOT).resolve("wps.json");
    }

    private static Map<String, Point> load(CommandSourceStack source) throws IOException {
        Path path = file(source);
        if (!Files.exists(path)) return new TreeMap<>();
        try {
            Map<String, Point> map = GSON.fromJson(Files.readString(path),
                new TypeToken<TreeMap<String, Point>>() {}.getType());
            return map == null ? new TreeMap<>() : map;
        } catch (RuntimeException e) {
            throw new IOException("wps.json is damaged", e);
        }
    }

    private static void save(CommandSourceStack source, Map<String, Point> map) throws IOException {
        Files.writeString(file(source), GSON.toJson(map));
    }

    private static int ok(CommandSourceStack source, String text) {
        source.sendSuccess(() -> Component.literal(text), false);
        return 1;
    }

    private static int fail(CommandSourceStack source, String text) {
        source.sendFailure(Component.literal(text));
        return 0;
    }

    private int add(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        ServerPlayer player = source.getPlayerOrException();
        String name = StringArgumentType.getString(ctx, "name");
        try {
            Map<String, Point> map = load(source);
            if (map.containsKey(name)) return fail(source, name + " already exists. Remove it first.");
            map.put(name, new Point(player.level().dimension().identifier().toString(),
                player.getX(), player.getY(), player.getZ(), player.getYRot(), player.getXRot()));
            save(source, map);
            return ok(source, "Added waypoint " + name);
        } catch (IOException e) {
            return fail(source, "Could not save waypoint: " + e.getMessage());
        }
    }

    private int go(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        ServerPlayer player = source.getPlayerOrException();
        String name = StringArgumentType.getString(ctx, "name");
        try {
            Point p = load(source).get(name);
            if (p == null) return fail(source, "No waypoint called " + name);
            for (ServerLevel level : source.getServer().getAllLevels()) {
                if (level.dimension().identifier().toString().equals(p.dim())) {
                    player.stopRiding();
                    player.teleportTo(level, p.x(), p.y(), p.z(), Set.of(), p.yaw(), p.pitch(), true);
                    player.resetFallDistance();
                    return ok(source, "Travelled to " + name);
                }
            }
            return fail(source, "That dimension no longer exists.");
        } catch (IOException e) {
            return fail(source, "Could not read waypoints: " + e.getMessage());
        }
    }

    private int remove(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        String name = StringArgumentType.getString(ctx, "name");
        try {
            Map<String, Point> map = load(source);
            if (map.remove(name) == null) return fail(source, "No waypoint called " + name);
            save(source, map);
            return ok(source, "Removed waypoint " + name);
        } catch (IOException e) {
            return fail(source, "Could not remove waypoint: " + e.getMessage());
        }
    }

    private int list(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        try {
            Map<String, Point> map = load(source);
            if (map.isEmpty()) return ok(source, "No waypoints yet. Use /wps add <name>");
            StringBuilder out = new StringBuilder("Waypoints:");
            map.forEach((name, p) -> out.append(String.format("%n%s: %.0f %.0f %.0f (%s)",
                name, p.x(), p.y(), p.z(), p.dim().replace("minecraft:", ""))));
            return ok(source, out.toString().replace("\r", ""));
        } catch (IOException e) {
            return fail(source, "Could not read waypoints: " + e.getMessage());
        }
    }
}
