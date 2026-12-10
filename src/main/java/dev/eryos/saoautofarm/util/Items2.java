package dev.eryos.saoautofarm.util;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.HashMap;
import java.util.Map;

/** Identificación de items custom del servidor por su componente item_model. */
public final class Items2 {
	private Items2() {
	}

	/** Clave estable del item: item_model si lo tiene (items de ItemsAdder), si no el id vanilla. */
	public static String key(ItemStack stack) {
		if (stack == null || stack.isEmpty()) return null;
		Identifier model = stack.get(DataComponents.ITEM_MODEL);
		if (model != null) return model.toString();
		return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
	}

	public static Map<String, Integer> counts(Player player) {
		Map<String, Integer> m = new HashMap<>();
		Inventory inv = player.getInventory();
		for (int i = 0; i < inv.getContainerSize(); i++) {
			ItemStack s = inv.getItem(i);
			String k = key(s);
			if (k != null) m.merge(k, s.getCount(), Integer::sum);
		}
		return m;
	}

	public static Map<String, String> names(Player player) {
		Map<String, String> m = new HashMap<>();
		Inventory inv = player.getInventory();
		for (int i = 0; i < inv.getContainerSize(); i++) {
			ItemStack s = inv.getItem(i);
			String k = key(s);
			if (k != null) m.putIfAbsent(k, Text.clean(s.getHoverName().getString()));
		}
		return m;
	}

	/** ItemStack de muestra para dibujar un item del servidor en la UI. */
	public static ItemStack display(String itemKey) {
		if (itemKey == null) return ItemStack.EMPTY;
		Identifier id = Identifier.tryParse(itemKey);
		if (id == null) return ItemStack.EMPTY;
		ItemStack s = new ItemStack(Items.PAPER);
		s.set(DataComponents.ITEM_MODEL, id);
		return s;
	}

	/** Primer slot del hotbar cuyo item_model empieza por el prefijo, o -1. */
	public static int hotbarSlot(Player player, String prefix) {
		for (int i = 0; i < 9; i++) {
			String k = key(player.getInventory().getItem(i));
			if (k != null && k.startsWith(prefix)) return i;
		}
		return -1;
	}
}
