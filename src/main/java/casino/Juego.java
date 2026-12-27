package casino;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.levelgen.Heightmap;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Lógica de los eventos en el servidor. */
public class Juego {
    static final String JEFE = "Jefe de las maquinitas";
    static final float[] VELOCIDADES = {0.6f, 1f, 1.7f};
    static final Set<UUID> vivos = new HashSet<>();
    static boolean jefeMuerto;
    static final Map<UUID, String> lugares = new HashMap<>();

    static void consola(MinecraftServer s, String c) {
        s.getCommands().performPrefixedCommand(s.createCommandSourceStack().withSuppressedOutput(), c);
    }

    // dificultad por evento: 0 fácil, 1 normal, 2 difícil, 3 apagado
    static int[] dif = {1, 1, 1, 1, 1, 1, 1};
    static int velocidad = 1;

    private static Evento actual;
    private static boolean jugando;
    private static int reloj, x, y, z;
    private static String dim = "minecraft:overworld";
    private static BlockPos cofre, meta;
    private static ServerLevel mundo;
    private static final Map<UUID, String> modos = new HashMap<>();
    private static final Random azar = new Random();

    private static Path archivo() { return FabricLoader.getInstance().getConfigDir().resolve("minecasino.txt"); }

    static String config() {
        StringBuilder s = new StringBuilder().append(velocidad);
        for (int d : dif) s.append(d);
        return s.toString();
    }

    static void cargar() {
        try {
            String s = Files.readString(archivo()).trim();
            velocidad = s.charAt(0) - '0';
            for (int i = 0; i < dif.length; i++) dif[i] = s.charAt(i + 1) - '0';
        } catch (Exception e) { /* se usan los valores por defecto */ }
    }

    static void enviar(MinecraftServer s, String orden) {
        for (ServerPlayer p : s.getPlayerList().getPlayers())
            if (ServerPlayNetworking.canSend(p, MineCasino.Orden.TYPE))
                ServerPlayNetworking.send(p, new MineCasino.Orden(orden));
    }

    static void pedido(MinecraftServer s, ServerPlayer admin, String v) {
        String[] a = v.split(":");
        if (a[0].equals("parar")) { parar(s); return; }
        if (a[0].equals("revivir")) {
            consola(s, "tp @a[tag=mc_muerto] " + admin.getScoreboardName());
            consola(s, "gamemode survival @a[tag=mc_muerto]");
            consola(s, "tag @a[tag=mc_muerto] remove mc_muerto");
            return;
        }
        if (a[0].equals("jugar")) {
            int i = Integer.parseInt(a[1]);
            if (actual != null || dif[i] == 3) return;
            actual = Evento.values()[i];
            jugando = false;
            x = admin.blockPosition().getX();
            y = admin.blockPosition().getY();
            z = admin.blockPosition().getZ();
            mundo = admin.level();
            dim = admin.level().dimension().identifier().toString();
            reloj = (int) Math.ceil(215 / VELOCIDADES[velocidad]) + 200;
            enviar(s, "girar:" + i + ":" + velocidad);
            return;
        }
        if (a[0].equals("dif")) { int i = Integer.parseInt(a[1]); dif[i] = (dif[i] + 1) % 4; }
        if (a[0].equals("vel")) velocidad = (velocidad + 1) % 3;
        try { Files.writeString(archivo(), config()); } catch (Exception e) { /* sin guardar */ }
        ServerPlayNetworking.send(admin, new MineCasino.Orden((a[0].equals("abrir") ? "panel:" : "cfg:") + config()));
    }

    private static void cmd(MinecraftServer s, String c) {
        s.getCommands().performPrefixedCommand(s.createCommandSourceStack().withSuppressedOutput(),
            "execute in " + dim + " run " + c);
    }

    private static void decir(MinecraftServer s, String texto) {
        int rgb = actual.color & 0xFFFFFF;
        s.getPlayerList().broadcastSystemMessage(
            Component.literal("[Evento] " + texto).withStyle(e -> e.withColor(rgb)), false);
    }

    private static List<ServerPlayer> participantes(MinecraftServer s) {
        return s.getPlayerList().getPlayers().stream().filter(p -> !p.isSpectator()).toList();
    }

    private static void iniciar(MinecraftServer s) {
        jugando = true;
        jefeMuerto = false;
        vivos.clear();
        participantes(s).forEach(p -> vivos.add(p.getUUID()));
        int d = dif[actual.ordinal()];
        int alto = y + 30;
        reloj = 20 * 180; // 3 minutos
        switch (actual) {
            case PVP -> participantes(s).forEach(p -> {
                String n = p.getScoreboardName();
                cmd(s, "give " + n + " " + (d == 0 ? "diamond_sword" : d == 1 ? "iron_sword" : "stone_sword"));
                cmd(s, "give " + n + " golden_apple " + (3 - d));
            });
            case TESORO -> {
                int r = 20 + d * 25;
                int cx = x + azar.nextInt(r * 2) - r, cz = z + azar.nextInt(r * 2) - r;
                int cy = mundo.getHeight(Heightmap.Types.MOTION_BLOCKING, cx, cz);
                cofre = new BlockPos(cx, cy, cz);
                cmd(s, "setblock " + cx + " " + cy + " " + cz + " chest keep");
                cmd(s, "item replace block " + cx + " " + cy + " " + cz + " container.13 with diamond " + (8 - d * 2));
                decir(s, "El cofre está cerca de X " + (cx / 10 * 10) + ", Z " + (cz / 10 * 10) + ", altura " + cy);
            }
            case PARKOUR -> {
                int salto = 3 + d / 2;
                cmd(s, "fill " + (x - 2) + " " + alto + " " + (z - 2) + " " + (x + 2) + " " + alto + " " + z + " emerald_block keep");
                int px = x, py = alto, pz = z;
                for (int i = 0; i < 12 + d * 4; i++) {
                    pz += salto;
                    px += azar.nextInt(3) - 1;
                    if (i % 4 == 3) py++;
                    cmd(s, "setblock " + px + " " + py + " " + pz + " lime_concrete keep");
                }
                meta = new BlockPos(px, py, pz + salto);
                cmd(s, "setblock " + px + " " + py + " " + (pz + salto) + " gold_block keep");
                cmd(s, "effect give @a resistance 200 4 true");
                cmd(s, "tp @a[gamemode=!spectator] " + x + " " + (alto + 1) + " " + (z - 1));
            }
            case SPLEEF -> {
                int r = 12 - d * 3;
                cmd(s, "fill " + (x - r) + " " + alto + " " + (z - r) + " " + (x + r) + " " + alto + " " + (z + r) + " snow_block keep");
                cmd(s, "effect give @a resistance 200 4 true");
                cmd(s, "tp @a[gamemode=!spectator] " + x + " " + (alto + 1) + " " + z);
                cmd(s, "give @a[gamemode=!spectator] diamond_shovel[enchantments={efficiency:5}]");
            }
            case CONSTRUCCION -> {
                String[] temas = {"una casa del árbol", "un dragón", "un casino", "un barco", "tu comida favorita"};
                decir(s, "Tema: " + temas[azar.nextInt(temas.length)]);
                reloj = 20 * 60 * (8 - d * 3);
                modos.clear();
                participantes(s).forEach(p -> {
                    modos.put(p.getUUID(), p.gameMode().getName());
                    cmd(s, "gamemode creative " + p.getScoreboardName());
                });
            }
            case JEFE -> {
                int vida = 100 + d * 150;
                cmd(s, "summon ravager " + (x + 6) + " " + y + " " + z + " {CustomName:\"" + JEFE
                    + "\",PersistenceRequired:1b,attributes:[{id:\"minecraft:max_health\",base:" + vida
                    + "}],Health:" + vida + "f}");
                reloj = 20 * 600;
            }
            case CREEPERS -> {
                participantes(s).forEach(p -> {
                    for (int i = 0; i <= d; i++)
                        cmd(s, "summon creeper " + (p.getBlockX() + 8 + i * 2) + " " + p.getBlockY() + " "
                            + (p.getBlockZ() + 5) + " {powered:1b,Tags:[\"mc_creeper\"]}");
                });
                reloj = 20 * 90;
            }
        }
    }

    static void tick(MinecraftServer s) {
        if (actual == null) return;
        reloj--;
        if (!jugando) {
            if (reloj == 200) decir(s, actual.nombre + ": " + actual.linea1 + " " + actual.linea2);
            if (reloj <= 0) iniciar(s);
            return;
        }
        for (ServerPlayer p : participantes(s)) {
            if (!vivos.contains(p.getUUID())) continue;
            if (actual == Evento.PARKOUR) {
                if (p.getY() < y + 26) cmd(s, "tp " + p.getScoreboardName() + " " + x + " " + (y + 31) + " " + (z - 1));
                if (p.blockPosition().below().equals(meta)) { ganar(s, p.getScoreboardName()); return; }
            }
            if (actual == Evento.SPLEEF && p.getY() < y + 28) {
                vivos.remove(p.getUUID());
                cmd(s, "tp " + p.getScoreboardName() + " " + x + " " + y + " " + z);
                decir(s, p.getScoreboardName() + " cayó.");
            }
        }
        vivos.removeIf(id -> s.getPlayerList().getPlayer(id) == null);
        boolean eliminacion = actual == Evento.PVP || actual == Evento.SPLEEF;
        if (eliminacion && vivos.size() <= 1 && s.getPlayerList().getPlayers().size() > 1) {
            ServerPlayer g = vivos.isEmpty() ? null : s.getPlayerList().getPlayer(vivos.iterator().next());
            ganar(s, g == null ? "nadie" : g.getScoreboardName());
        } else if (actual == Evento.JEFE && jefeMuerto) {
            ganar(s, "todos los jugadores");
        } else if (reloj <= 0) {
            decir(s, "¡Se acabó el tiempo!");
            parar(s);
        }
    }

    static void abrirBloque(ServerPlayer p, BlockPos pos) {
        if (jugando && actual == Evento.TESORO && pos.equals(cofre))
            ganar(p.level().getServer(), p.getScoreboardName());
    }

    private static void ganar(MinecraftServer s, String nombre) {
        decir(s, "¡Ganador: " + nombre + "!");
        cofre = null; // el ganador conserva el cofre
        parar(s);
    }

    static void parar(MinecraftServer s) {
        if (actual == null) return;
        int alto = y + 30;
        if (jugando) switch (actual) {
            case TESORO -> { if (cofre != null) cmd(s, "setblock " + cofre.getX() + " " + cofre.getY() + " " + cofre.getZ() + " air"); }
            case PARKOUR -> {
                for (String b : new String[]{"emerald_block", "lime_concrete", "gold_block"})
                    for (int dy = 0; dy <= 6; dy++)
                        cmd(s, "fill " + (x - 30) + " " + (alto + dy) + " " + (z - 2) + " " + (x + 30) + " " + (alto + dy) + " " + (z + 100) + " air replace " + b);
                cmd(s, "tp @a[gamemode=!spectator] " + x + " " + y + " " + z);
            }
            case SPLEEF -> {
                cmd(s, "fill " + (x - 12) + " " + alto + " " + (z - 12) + " " + (x + 12) + " " + alto + " " + (z + 12) + " air replace snow_block");
                cmd(s, "tp @a[gamemode=!spectator] " + x + " " + y + " " + z);
            }
            case CONSTRUCCION -> modos.forEach((id, modo) -> {
                ServerPlayer p = s.getPlayerList().getPlayer(id);
                if (p != null && !p.isSpectator()) cmd(s, "gamemode " + modo + " " + p.getScoreboardName());
            });
            case JEFE -> cmd(s, "kill @e[type=ravager,name=\"" + JEFE + "\"]");
            case CREEPERS -> cmd(s, "kill @e[tag=mc_creeper]");
            default -> { }
        }
        actual = null;
        jugando = false;
        enviar(s, "parar");
    }
}
