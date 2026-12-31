package dev.godorb;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import java.util.*;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;

public class GodOrb implements ModInitializer {
    public static final String BOOK = "The Book Of Knownledge";

    private static final String[] QUESTIONS = {
        "What is the Book of Knownledge?", "Who wrote it?", "What power does it hold?",
        "Why was it hidden?", "What is its price?"};
    private static final String[][] ANSWERS = {
        {"It is the memory of every block ever placed.", "What the world forgets, its pages keep."},
        {"No single hand wrote it.", "The first miner began it. I finished it in the dark."},
        {"It calls any item, binds enchantments, bends the rules of life,", "and it calls me to your side."},
        {"Because knowledge without patience burns.", "So I sealed it in light, above an altar, at the heart of all."},
        {"No emerald can buy it.", "Its price is that you keep building."}};

    private static final class Session {
        final ArrayDeque<String> lines = new ArrayDeque<>();
        final Set<Integer> asked = new HashSet<>();
        String line = "";
        int lineTicks;
        Runnable after;
        boolean inVoid, awaitingJoin, follow = true;
        int tour = -1, tourTicks;
        double[] ride;           // destination while riding to coordinates
        double mx, my, mz;       // mount position
        double gx, gy, gz;       // god position
        int voidTicks;
    }

    private static final Map<UUID, Session> SESSIONS = new HashMap<>();
    private static int altarY = Integer.MIN_VALUE;
    private static boolean voidBuilt;
    private static int nearAltar;
    private static long time;

    @Override
    public void onInitialize() {
        ServerTickEvents.END_SERVER_TICK.register(GodOrb::tick);
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
            run(server, "kill @e[tag=" + mountTag(handler.getPlayer()) + "]"));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            run(server, "kill @e[tag=" + mountTag(handler.getPlayer()) + "]");
            SESSIONS.remove(handler.getPlayer().getUUID());
        });
        ServerLifecycle.register();
        ServerMessageEvents.CHAT_MESSAGE.register((message, player, params) -> {
            Session s = SESSIONS.get(player.getUUID());
            if (s != null && s.awaitingJoin) {
                String text = message.signedContent().trim().toLowerCase(Locale.ROOT);
                if (text.startsWith("yes")) join(player, s, true);
                else if (text.startsWith("no")) join(player, s, false);
            }
        });
        registerCommands();
    }

    /** Forget per-world state when a server stops. */
    private static final class ServerLifecycle {
        static void register() {
            net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
                SESSIONS.clear();
                altarY = Integer.MIN_VALUE;
                voidBuilt = false;
                nearAltar = 0;
            });
        }
    }

    // ------------------------------------------------------------------ commands

    private static void registerCommands() {
        CommandRegistrationCallback.EVENT.register((dispatcher, access, env) -> dispatcher.register(
            Commands.literal("godorb")
            .then(Commands.literal("ask").then(Commands.argument("n", IntegerArgumentType.integer(1, 5)).executes(c -> {
                ask(c.getSource().getPlayerOrException(), IntegerArgumentType.getInteger(c, "n") - 1);
                return 1;
            })))
            .then(Commands.literal("join").then(Commands.argument("answer", StringArgumentType.word()).executes(c -> {
                ServerPlayer p = c.getSource().getPlayerOrException();
                Session s = session(p);
                if (s.awaitingJoin) join(p, s, StringArgumentType.getString(c, "answer").equalsIgnoreCase("yes"));
                return 1;
            })))
            .then(Commands.literal("give").then(Commands.argument("spec", StringArgumentType.greedyString()).executes(c -> {
                ServerPlayer p = c.getSource().getPlayerOrException();
                if (hasBook(p)) give(p, StringArgumentType.getString(c, "spec"));
                return 1;
            })))
            .then(Commands.literal("mode").then(Commands.argument("mode", StringArgumentType.word()).executes(c -> {
                ServerPlayer p = c.getSource().getPlayerOrException();
                String mode = StringArgumentType.getString(c, "mode");
                if (hasBook(p) && (mode.equals("survival") || mode.equals("creative")))
                    run(p, "gamemode " + mode + " " + name(p));
                return 1;
            })))
            .then(Commands.literal("ride")
                .then(Commands.argument("x", DoubleArgumentType.doubleArg(-29999000, 29999000))
                .then(Commands.argument("y", DoubleArgumentType.doubleArg(-60, 319))
                .then(Commands.argument("z", DoubleArgumentType.doubleArg(-29999000, 29999000)).executes(c -> {
                    ServerPlayer p = c.getSource().getPlayerOrException();
                    Session s = session(p);
                    if (hasBook(p) && s.tour < 0) {
                        s.ride = new double[]{DoubleArgumentType.getDouble(c, "x"),
                            DoubleArgumentType.getDouble(c, "y"), DoubleArgumentType.getDouble(c, "z")};
                        mount(p, s, p.getX(), p.getY() + 0.5, p.getZ());
                        say(s, "Hold on to the light.");
                    }
                    return 1;
                })))))
            .then(Commands.literal("follow").executes(c -> {
                ServerPlayer p = c.getSource().getPlayerOrException();
                Session s = session(p);
                s.follow = !s.follow;
                say(s, s.follow ? "I walk beside you." : "I will wait in the light.");
                return 1;
            }))
            .then(Commands.literal("help").executes(c -> {
                ServerPlayer p = c.getSource().getPlayerOrException();
                if (hasBook(p)) {
                    for (String fx : new String[]{"instant_health 1 3", "saturation 2 5", "night_vision 300",
                            "resistance 60 1", "fire_resistance 300", "water_breathing 300"})
                        run(p, "effect give " + name(p) + " minecraft:" + fx + " true");
                    say(session(p), "Be healed, be fed, and see in the dark.");
                }
                return 1;
            }))));
    }

    private static void ask(ServerPlayer p, int i) {
        Session s = session(p);
        if (!dim(p).contains("godorb:void") || s.tour >= 0 || !s.lines.isEmpty()) return;
        s.asked.add(i);
        say(s, ANSWERS[i]);
        s.after = () -> {
            if (s.asked.size() < QUESTIONS.length) menu(p, s);
            else {
                say(s, "You have asked all five.", "Will you join me?");
                s.after = () -> {
                    s.awaitingJoin = true;
                    run(p, "tellraw " + name(p) + " [" + button("[ YES, I will join you ]", "godorb join yes")
                        + ",\"   \"," + button("[ No ]", "godorb join no") + "]");
                };
            }
        };
    }

    private static void menu(ServerPlayer p, Session s) {
        run(p, "tellraw " + name(p) + " {text:\"— Ask The Manifestation about the Book —\",color:\"gray\"}");
        for (int i = 0; i < QUESTIONS.length; i++) {
            String mark = s.asked.contains(i) ? "✔ " : "➤ ";
            run(p, "tellraw " + name(p) + " " + button(mark + QUESTIONS[i], "godorb ask " + (i + 1)));
        }
    }

    private static String button(String label, String command) {
        return "{text:\"" + label + "\",color:\"white\",click_event:{action:\"run_command\",command:\"" + command + "\"}}";
    }

    private static void join(ServerPlayer p, Session s, boolean yes) {
        s.awaitingJoin = false;
        if (yes) {
            say(s, "Then walk with me.");
            s.after = () -> startStop(p, s, 0);
        } else {
            say(s, "The door stays open. Say yes when you are ready.");
            s.after = () -> s.awaitingJoin = true;
        }
    }

    // ------------------------------------------------------------------ the tour

    private static final String[] TOUR_DIM = {"minecraft:overworld", "minecraft:the_nether", "minecraft:the_end"};
    private static final double[][] TOUR_AT = {{0.5, 130, 0.5}, {0.5, 80, 0.5}, {0.5, 100, 0.5}};
    private static final String[][] TOUR_LINES = {
        {"The Overworld. Every story begins with a single tree.",
         "Old tales say the first dawn rose over an empty land,", "waiting for someone to punch wood and dream."},
        {"The Nether. Fire that never learned to sleep.",
         "Legend says the ruined portals are doors", "left open by those who never came home."},
        {"The End. Here the dragon guards the last silence.",
         "The oldest whisper says the stars here are not stars,", "but every world that was ever deleted, still dreaming."}};

    private static void startStop(ServerPlayer p, Session s, int stop) {
        run(p, "kill @e[tag=" + mountTag(p) + "]");
        s.ride = null;
        s.tour = stop;
        s.tourTicks = 0;
        s.lines.clear();
        s.line = "";
        s.after = null;
        double[] at = TOUR_AT[stop];
        run(p, "effect give " + name(p) + " minecraft:resistance 120 4 true");
        run(p, "effect give " + name(p) + " minecraft:fire_resistance 120 0 true");
        run(p, "effect give " + name(p) + " minecraft:night_vision 120 0 true");
        run(p, "execute in " + TOUR_DIM[stop] + " run tp " + name(p) + " " + (at[0] + 12) + " " + at[1] + " " + at[2]);
    }

    private static void tourTick(ServerPlayer p, Session s) {
        double[] at = TOUR_AT[s.tour];
        s.tourTicks++;
        if (s.tourTicks < 60) {
            if (p.getVehicle() == null) run(p, "execute in " + TOUR_DIM[s.tour] + " run tp " + name(p)
                + " " + (at[0] + 12) + " " + at[1] + " " + at[2]);
            return;
        }
        ServerLevel level = (ServerLevel) p.level();
        if (s.tourTicks == 60) {
            if (s.tour == 1) clearBubble(level);
            mount(p, s, at[0] + 12, at[1], at[2]);
            say(s, TOUR_LINES[s.tour]);
            s.after = () -> {
                if (s.tour < TOUR_DIM.length - 1) startStop(p, s, s.tour + 1);
                else finishTour(p, s);
            };
        }
        double a = (s.tourTicks - 60) * 0.02;
        moveMount(p, s, at[0] + Math.cos(a) * 12, at[1], at[2] + Math.sin(a) * 12);
        s.gx = at[0]; s.gy = at[1] + 4; s.gz = at[2];
        if (time % 3 == 0) GodRender.draw(level, s.gx, s.gy, s.gz, 0.8, time);
    }

    private static void finishTour(ServerPlayer p, Session s) {
        s.tour = -1;
        run(p, "kill @e[tag=" + mountTag(p) + "]");
        run(p, "execute in minecraft:overworld run tp " + name(p) + " 0.5 " + (Math.max(altarY, 64) + 1) + " 4.5 180 0");
        run(p, "effect give " + name(p) + " minecraft:slow_falling 10 0 true");
        run(p, "give " + name(p) + " minecraft:book[minecraft:custom_data={godorb_book:1b},"
            + "minecraft:custom_name={text:\"" + BOOK + "\",color:\"white\",bold:true,italic:false},"
            + "minecraft:enchantment_glint_override=true,minecraft:max_stack_size=1]");
        s.follow = true;
        say(s, "Take it. " + BOOK + " is yours.", "Open it, and I will answer.");
    }

    private static void clearBubble(ServerLevel level) {
        for (int x = -15; x <= 15; x++)
            for (int z = -15; z <= 15; z++)
                if (x * x + z * z <= 225)
                    for (int y = 77; y <= 87; y++)
                        level.setBlock(new BlockPos(x, y, z), Blocks.AIR.defaultBlockState(), 2);
    }

    // ------------------------------------------------------------------ riding

    private static void mount(ServerPlayer p, Session s, double x, double y, double z) {
        run(p, "ride " + name(p) + " dismount");
        run(p, "kill @e[tag=" + mountTag(p) + "]");
        s.mx = x; s.my = y; s.mz = z;
        run(p, "execute in " + dimId(p) + " run summon minecraft:armor_stand " + x + " " + y + " " + z
            + " {Invisible:1b,Marker:1b,NoGravity:1b,Invulnerable:1b,Tags:[\"" + mountTag(p) + "\"]}");
        run(p, "execute in " + dimId(p) + " run ride " + name(p) + " mount @e[tag=" + mountTag(p) + ",limit=1]");
    }

    private static void moveMount(ServerPlayer p, Session s, double x, double y, double z) {
        s.mx = x; s.my = y; s.mz = z;
        run(p, "execute in " + dimId(p) + " run tp @e[tag=" + mountTag(p) + ",limit=1] " + x + " " + y + " " + z);
        if (p.getVehicle() == null)
            run(p, "execute in " + dimId(p) + " run ride " + name(p) + " mount @e[tag=" + mountTag(p) + ",limit=1]");
    }

    private static void rideTick(ServerPlayer p, Session s) {
        double[] to = s.ride;
        double dx = to[0] - s.mx, dz = to[2] - s.mz, flat = Math.hypot(dx, dz);
        double cruise = Math.max(200, to[1]);
        double wantY = flat > 60 ? cruise : to[1];
        double step = Math.min(1.2, flat);
        double nx = flat < 0.01 ? to[0] : s.mx + dx / flat * step;
        double nz = flat < 0.01 ? to[2] : s.mz + dz / flat * step;
        double ny = s.my + Math.max(-1.5, Math.min(1.0, wantY - s.my));
        run(p, "effect give " + name(p) + " minecraft:resistance 3 4 true");
        moveMount(p, s, nx, ny, nz);
        ServerLevel level = (ServerLevel) p.level();
        if (time % 3 == 0) GodRender.draw(level, nx, ny - 1.5, nz, 0.35, time);
        if (flat < 1.5 && Math.abs(to[1] - ny) < 1.5) {
            s.ride = null;
            double y = to[1];
            BlockPos pos = BlockPos.containing(to[0], y, to[2]);
            if (!level.getBlockState(pos).isAir() && dim(p).contains("overworld"))
                y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, pos.getX(), pos.getZ());
            run(p, "ride " + name(p) + " dismount");
            run(p, "kill @e[tag=" + mountTag(p) + "]");
            run(p, "execute in " + dimId(p) + " run tp " + name(p) + " " + to[0] + " " + y + " " + to[2]);
            run(p, "effect give " + name(p) + " minecraft:slow_falling 8 0 true");
            say(s, "We have arrived.");
        }
    }

    // ------------------------------------------------------------------ main loop

    private static void tick(MinecraftServer server) {
        time++;
        ServerLevel overworld = server.overworld();
        if (server.getPlayerList().getPlayers().isEmpty()) return;
        if (altarY == Integer.MIN_VALUE) buildAltar(server, overworld);

        boolean someoneNear = false;
        for (ServerPlayer p : new ArrayList<>(server.getPlayerList().getPlayers())) {
            if (!p.isAlive()) continue;
            Session s = session(p);
            boolean inVoid = dim(p).contains("godorb:void");

            if (dim(p).contains("minecraft:overworld") && s.tour < 0) {
                double dx = p.getX() - 0.5, dz = p.getZ() - 0.5;
                if (dx * dx + dz * dz < 48 * 48) someoneNear = true;
                // jumping into the orb
                if (s.ride == null && !p.onGround() && dx * dx + dz * dz < 3.2
                        && p.getY() > altarY + 0.6 && p.getY() < altarY + 4.5) {
                    enterVoid(server, p);
                    continue;
                }
            }

            if (inVoid && !s.inVoid && s.tour < 0) {
                greet(p, s);
                s.voidTicks = 0;
                run(p, "execute in godorb:void run forceload add -80 -80 80 80");
            }
            s.inVoid = inVoid;

            if (s.tour >= 0) tourTick(p, s);
            else if (inVoid) voidTick(p, s);
            else if (s.ride != null) rideTick(p, s);
            else if (s.follow && hasBook(p)) followTick(p, s);

            speak(p, s);
        }

        if (someoneNear) {
            nearAltar++;
            if (nearAltar > 60 && nearAltar % 20 == 0) orbTick(server, overworld);
        } else nearAltar = 0;
    }

    private static void orbTick(MinecraftServer server, ServerLevel level) {
        double y = altarY + 2.8;
        run(server, "execute unless entity @e[tag=godorb_orb] run summon minecraft:text_display 0.5 " + y + " 0.5 "
            + "{Tags:[\"godorb_orb\"],billboard:\"center\",background:0,brightness:{sky:15,block:15},"
            + "text:{text:\"\uE000\",font:\"godorb:orb\"},transformation:" + transform(2.4) + "}");
        double scale = (nearAltar / 20) % 2 == 0 ? 2.7 : 2.3;
        run(server, "data merge entity @e[tag=godorb_orb,limit=1] {start_interpolation:0,interpolation_duration:20,transformation:"
            + transform(scale) + "}");
        level.sendParticles(ParticleTypes.END_ROD, 0.5, y, 0.5, 6, 0.9, 0.9, 0.9, 0.01);
    }

    private static String transform(double s) {
        return "{translation:[0f,0f,0f],left_rotation:[0f,0f,0f,1f],scale:[" + s + "f," + s + "f," + s
            + "f],right_rotation:[0f,0f,0f,1f]}";
    }

    private static void enterVoid(MinecraftServer server, ServerPlayer p) {
        for (ServerLevel level : server.getAllLevels()) {
            if (!level.dimension().toString().contains("godorb:void") || voidBuilt) continue;
            for (int x = -50; x < 50; x++)
                for (int z = -50; z < 50; z++) {
                    level.setBlock(new BlockPos(x, 64, z), Blocks.BARRIER.defaultBlockState(), 2);
                    if (x == -50 || x == 49 || z == -50 || z == 49)
                        for (int y = 65; y <= 84; y++)
                            level.setBlock(new BlockPos(x, y, z), Blocks.BARRIER.defaultBlockState(), 2);
                }
            voidBuilt = true;
        }
        run(p, "playsound minecraft:block.portal.travel master " + name(p) + " ~ ~ ~ 0.4 1.6");
        run(p, "execute in godorb:void run tp " + name(p) + " 0.5 65 0.5 0 -15");
    }

    private static void greet(ServerPlayer p, Session s) {
        s.asked.clear();
        s.awaitingJoin = false;
        s.lines.clear();
        s.line = "";
        say(s, "...", "You touched the light, " + name(p) + ".", "I am The Manifestation.", "Ask me about " + BOOK + ".");
        s.after = () -> menu(p, s);
    }

    private static void voidTick(ServerPlayer p, Session s) {
        ServerLevel level = (ServerLevel) p.level();
        if (p.getY() < 60) run(p, "execute in godorb:void run tp " + name(p) + " 0.5 65 0.5");
        if (time % 2 == 0)
            level.sendParticles(ParticleTypes.CHERRY_LEAVES, p.getX(), 74, p.getZ(), 14, 14, 3, 14, 0);
        if (++s.voidTicks == 100) buildSky(p);
        s.gx = 0.5; s.gy = 71 + Math.sin(time * 0.05) * 0.4; s.gz = 14.5;
        if (time % 3 == 0) GodRender.draw(level, s.gx, s.gy, s.gz, 1.0, time);
    }

    /** Ceiling and four walls of 3x3 glowing tiles, each facing inward. */
    private static void buildSky(ServerPlayer p) {
        double t = 160.0 / 3, h = 80;
        String[] turn = {"[0.7071f,0f,0f,0.7071f]", "[0f,0f,0f,1f]", "[0f,1f,0f,0f]",
            "[0f,0.7071f,0f,0.7071f]", "[0f,-0.7071f,0f,0.7071f]"};
        for (int face = 0; face < 5; face++)
            for (int i = -1; i <= 1; i++)
                for (int j = -1; j <= 1; j++) {
                    double a = i * t, b = j * t;
                    double[] at = switch (face) {
                        case 0 -> new double[]{a, 64 + h, b};
                        case 1 -> new double[]{a, 64 + b, -h};
                        case 2 -> new double[]{a, 64 + b, h};
                        case 3 -> new double[]{-h, 64 + b, a};
                        default -> new double[]{h, 64 + b, a};
                    };
                    String tag = "godorb_sky_" + face + "_" + (i + 1) + (j + 1);
                    run(p, "execute in godorb:void unless entity @e[tag=" + tag + "] run summon minecraft:text_display "
                        + at[0] + " " + at[1] + " " + at[2] + " {Tags:[\"" + tag + "\"],background:0,line_width:1000,"
                        + "view_range:10f,brightness:{sky:15,block:15},text:{text:\"\uE001\",font:\"godorb:sky\"},"
                        + "transformation:{translation:[0f,0f,0f],left_rotation:" + turn[face]
                        + ",scale:[8.35f,8.35f,8.35f],right_rotation:[0f,0f,0f,1f]}}");
                }
    }

    private static void followTick(ServerPlayer p, Session s) {
        double tx = p.getX() + 2.5, ty = p.getY() + 3.2, tz = p.getZ() + 2.5;
        if (Math.abs(tx - s.gx) + Math.abs(tz - s.gz) > 40) { s.gx = tx; s.gy = ty; s.gz = tz; }
        s.gx += (tx - s.gx) * 0.08;
        s.gy += (ty - s.gy) * 0.08;
        s.gz += (tz - s.gz) * 0.08;
        if (time % 4 == 0) GodRender.draw((ServerLevel) p.level(), s.gx, s.gy, s.gz, 0.22, time);
    }

    // ------------------------------------------------------------------ speech

    private static void say(Session s, String... lines) {
        s.lines.addAll(Arrays.asList(lines));
    }

    private static void speak(ServerPlayer p, Session s) {
        if (s.lineTicks > 0) {
            s.lineTicks--;
            if (s.lineTicks % 20 == 0 && s.lineTicks > 0) actionbar(p, s.line);
            return;
        }
        if (!s.lines.isEmpty()) {
            s.line = "The Manifestation: " + s.lines.poll();
            s.lineTicks = Math.max(60, s.line.length() * 2);
            actionbar(p, s.line);
            run(p, "playsound minecraft:block.amethyst_block.chime master " + name(p) + " ~ ~ ~ 1 0.7");
        } else if (s.after != null) {
            Runnable next = s.after;
            s.after = null;
            next.run();
        }
    }

    /** White to charcoal gradient above the hotbar. */
    private static void actionbar(ServerPlayer p, String line) {
        if (line.isEmpty()) return;
        StringBuilder out = new StringBuilder("[\"\"");
        for (int i = 0; i < line.length(); i++) {
            int v = 255 - (int) (165.0 * i / Math.max(1, line.length() - 1));
            char c = line.charAt(i);
            String esc = c == '"' || c == '\\' ? "\\" + c : String.valueOf(c);
            out.append(",{text:\"").append(esc).append("\",color:\"#")
               .append(String.format("%02x%02x%02x", v, v, v)).append("\"}");
        }
        run(p, "title " + name(p) + " actionbar " + out.append(']'));
    }

    // ------------------------------------------------------------------ the book

    public static boolean isBook(ItemStack stack) {
        return stack.is(Items.BOOK) && stack.has(DataComponents.CUSTOM_DATA)
            && stack.getHoverName().getString().equals(BOOK);
    }

    private static boolean hasBook(ServerPlayer p) {
        for (int i = 0; i < p.getInventory().getContainerSize(); i++)
            if (isBook(p.getInventory().getItem(i))) return true;
        return false;
    }

    /** spec = item;amount;color;bold;glint;enchants;name */
    private static void give(ServerPlayer p, String spec) {
        String[] f = spec.split(";", 7);
        if (f.length < 7 || !f[0].matches("([a-z0-9_.-]+:)?[a-z0-9_./-]+") || !f[1].matches("[0-9]{1,4}")
                || !f[2].matches("[a-z_]+")) {
            say(session(p), "I do not know that item.");
            return;
        }
        List<String> parts = new ArrayList<>();
        if (!f[6].isBlank()) {
            String n = f[6].replace("\\", "\\\\").replace("\"", "\\\"");
            parts.add("minecraft:custom_name={text:\"" + n + "\",color:\"" + f[2] + "\",bold:" + f[3].equals("true") + ",italic:false}");
        }
        if (f[4].equals("true")) parts.add("minecraft:enchantment_glint_override=true");
        List<String> enchants = new ArrayList<>();
        for (String e : f[5].toLowerCase(Locale.ROOT).replace(" ", "").split(",")) {
            if (!e.matches("([a-z_]+:)?[a-z_]+(:[0-9]{1,3})?")) continue;
            String id = e, level = "1";
            int cut = e.lastIndexOf(':');
            if (cut > 0 && e.substring(cut + 1).matches("[0-9]+")) {
                id = e.substring(0, cut);
                level = e.substring(cut + 1);
            }
            if (!id.contains(":")) id = "minecraft:" + id;
            int lv = Math.max(1, Math.min(255, Integer.parseInt(level)));
            enchants.add("\"" + id + "\":" + lv);
        }
        if (!enchants.isEmpty()) parts.add("minecraft:enchantments={" + String.join(",", enchants) + "}");
        String item = f[0] + (parts.isEmpty() ? "" : "[" + String.join(",", parts) + "]");
        int amount = Math.max(1, Math.min(6400, Integer.parseInt(f[1])));
        run(p, "give " + name(p) + " " + item + " " + amount);
        say(session(p), "It is done. If nothing came, check the spelling.");
    }

    // ------------------------------------------------------------------ building

    private static void buildAltar(MinecraftServer server, ServerLevel level) {
        level.getChunk(0, 0);
        run(server, "forceload add -20 -20 20 20");
        for (int y = 319; y > -60; y--)
            if (level.getBlockState(new BlockPos(0, y, 0)).is(Blocks.LODESTONE)) {
                altarY = y + 2;   // already built
                return;
            }
        level.getChunk(0, 0);
        int base = level.getHeight(Heightmap.Types.OCEAN_FLOOR, 0, 0) - 1;
        base = Math.max(base, 62);
        int height = 8;
        for (int x = -18; x <= 18; x++)
            for (int z = -18; z <= 18; z++) {
                double d = Math.sqrt(x * x + z * z);
                if (d > 18) continue;
                int top = base + (int) Math.round(height * Math.min(1, (18 - d) / 13.0));
                for (int y = base - 6; y <= base + height + 16; y++) {
                    Block b = y > top ? Blocks.AIR : y == top ? Blocks.GRASS_BLOCK : y > top - 3 ? Blocks.DIRT : Blocks.STONE;
                    if (y == top && (Math.abs(x) <= 1 || Math.abs(z) <= 1)) b = Blocks.SMOOTH_QUARTZ;
                    set(level, x, y, z, b);
                }
                if (b(x, z, 7) == 0 && d > 6 && d < 17) set(level, x, top + 1, z, Blocks.PINK_PETALS);
            }
        int floor = base + height;           // top block of the hill
        for (int x = -4; x <= 4; x++)
            for (int z = -4; z <= 4; z++) {
                boolean edge = Math.abs(x) == 4 || Math.abs(z) == 4;
                set(level, x, floor, z, edge ? Blocks.CHISELED_QUARTZ_BLOCK : Blocks.CALCITE);
                if (Math.abs(x) == 4 && Math.abs(z) == 4) {
                    for (int y = 1; y <= 5; y++) set(level, x, floor + y, z, Blocks.QUARTZ_PILLAR);
                    set(level, x, floor + 6, z, Blocks.SEA_LANTERN);
                }
            }
        set(level, 0, floor - 1, 0, Blocks.LODESTONE);
        set(level, 0, floor, 0, Blocks.SEA_LANTERN);
        altarY = floor + 1;                  // where a player's feet stand
    }

    private static int b(int x, int z, int mod) {
        return Math.floorMod(x * 31 + z * 17, mod);
    }

    private static void set(ServerLevel level, int x, int y, int z, Block block) {
        level.setBlock(new BlockPos(x, y, z), block.defaultBlockState(), 2);
    }

    // ------------------------------------------------------------------ helpers

    private static Session session(ServerPlayer p) {
        return SESSIONS.computeIfAbsent(p.getUUID(), id -> new Session());
    }

    private static String name(ServerPlayer p) {
        return p.getScoreboardName();
    }

    private static String mountTag(ServerPlayer p) {
        return "godorb_m_" + name(p);
    }

    private static String dim(ServerPlayer p) {
        return p.level().dimension().toString();
    }

    private static String dimId(ServerPlayer p) {
        String d = dim(p);
        return d.substring(d.indexOf('/') + 1, d.length() - 1).trim();
    }

    private static void run(MinecraftServer server, String command) {
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), command);
    }

    private static void run(ServerPlayer p, String command) {
        run(((ServerLevel) p.level()).getServer(), command);
    }
}
