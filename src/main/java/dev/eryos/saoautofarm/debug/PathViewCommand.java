package dev.eryos.saoautofarm.debug;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.network.chat.Component;

/** /saf verpath: activa o desactiva la visualización en tiempo real del camino y el panel de depuración. */
public final class PathViewCommand implements Command<FabricClientCommandSource> {
	@Override
	public int run(CommandContext<FabricClientCommandSource> context) {
		boolean enabled = PathVisualizer.toggle();
		String text = enabled
				? "Visualización del camino activada: verde = camino, amarillo = tramo actual, azul = nodos A*, naranja = "
				+ "saltos y búsqueda en curso, rojo = destino y obstáculos, magenta = dirección."
				: "Visualización del camino desactivada.";
		context.getSource().sendFeedback(Component.literal("§b[AutoFarm]§r " + text));
		return 1;
	}
}
