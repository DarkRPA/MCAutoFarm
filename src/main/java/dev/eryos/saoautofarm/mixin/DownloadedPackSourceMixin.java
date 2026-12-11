package dev.eryos.saoautofarm.mixin;

import dev.eryos.saoautofarm.catalog.ServerPackCatalogUpdater;
import net.minecraft.client.resources.server.DownloadedPackSource;
import net.minecraft.client.resources.server.PackReloadConfig;
import net.minecraft.server.packs.repository.Pack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Captura los resource packs del servidor justo cuando vanilla los carga (ya descargados y verificados en
 * .minecraft/downloads) para regenerar el catálogo del mod con ellos.
 */
@Mixin(DownloadedPackSource.class)
public abstract class DownloadedPackSourceMixin {
	@Inject(method = "loadRequestedPacks", at = @At("HEAD"))
	private void saf$onLoadServerPacks(List<PackReloadConfig.IdAndPath> packs, CallbackInfoReturnable<List<Pack>> cir) {
		List<Path> packFiles = new ArrayList<>();
		for (PackReloadConfig.IdAndPath pack : packs) packFiles.add(pack.path());
		ServerPackCatalogUpdater.onServerPacksLoaded(packFiles);
	}
}
