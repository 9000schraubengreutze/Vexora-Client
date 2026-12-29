package com.example.customclient.gui;

import java.io.IOException;
import java.io.InputStream;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;

import com.example.customclient.CustomClient;
import com.mojang.blaze3d.platform.NativeImage;
import net.fabricmc.fabric.api.resource.v1.ResourceLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.ResourceManager;

/**
 * Shared VEXORA brand name, logo texture and safe logo drawing.
 *
 * <p>The logo keeps its source aspect ratio and is only drawn when its texture
 * resource exists and decodes as a PNG of the expected size. The decoded image
 * is uploaded as a dynamic texture, so a missing, corrupt or unreadable file
 * never reaches the normal texture loader. Callers keep their VEXORA text
 * title as the fallback for that case or when the logo option is off.
 */
public final class ClientBranding {
	public static final String NAME = "VEXORA";
	public static final Identifier LOGO_TEXTURE = CustomClient.id("textures/gui/vexora_logo.png");
	public static final int LOGO_TEXTURE_WIDTH = 1672;
	public static final int LOGO_TEXTURE_HEIGHT = 941;
	private static volatile Boolean cachedLogoValid;

	private ClientBranding() {
	}

	/**
	 * Size of the logo fitted into a box, or 0 x 0 when the box is empty.
	 */
	public record LogoSize(int width, int height) {
		public boolean visible() {
			return this.width > 0 && this.height > 0;
		}
	}

	/**
	 * Decodes the logo off the render thread when the client reloads resource
	 * packs, then replaces or releases the dynamic logo texture on the render
	 * thread.
	 */
	public static void registerReloadListener() {
		ResourceLoader.get(PackType.CLIENT_RESOURCES).registerReloader(CustomClient.id("branding"),
				(sharedState, preparationExecutor, barrier, reloadExecutor) -> {
					CompletableFuture<Optional<NativeImage>> load = CompletableFuture.supplyAsync(
							() -> Optional.ofNullable(readLogoImage(sharedState.resourceManager())),
							preparationExecutor);
					AtomicBoolean applied = new AtomicBoolean();
					CompletableFuture<Void> reload = load.thenCompose(barrier::wait)
							.thenAcceptAsync(image -> {
								applyLogo(Minecraft.getInstance(), image.orElse(null));
								applied.set(true);
							}, reloadExecutor);
					reload.whenComplete((ignored, error) -> {
						if (error != null && !applied.get()) {
							load.thenAccept(image -> image.ifPresent(NativeImage::close));
						}
					});
					return reload;
				});
	}

	/**
	 * True when the logo resource is readable and its dynamic texture is
	 * installed. A missing or invalid logo returns false, so callers draw the
	 * VEXORA text title instead.
	 */
	public static boolean hasLogo(Minecraft client) {
		if (client == null) {
			return false;
		}

		Boolean cached = cachedLogoValid;

		if (cached != null) {
			return cached;
		}

		return loadLogo(client);
	}

	private static synchronized boolean loadLogo(Minecraft client) {
		if (cachedLogoValid != null) {
			return cachedLogoValid;
		}

		applyLogo(client, readLogoImage(client.getResourceManager()));
		return Boolean.TRUE.equals(cachedLogoValid);
	}

	private static NativeImage readLogoImage(ResourceManager manager) {
		if (manager == null) {
			return null;
		}

		NativeImage image = null;

		try (InputStream stream = manager.open(LOGO_TEXTURE)) {
			image = NativeImage.read(stream);

			if (image.getWidth() == LOGO_TEXTURE_WIDTH && image.getHeight() == LOGO_TEXTURE_HEIGHT) {
				return image;
			}
		} catch (IOException | RuntimeException exception) {
			// A missing, unreadable or corrupt PNG falls back to the text title.
		}

		if (image != null) {
			image.close();
		}

		return null;
	}

	private static void applyLogo(Minecraft client, NativeImage image) {
		if (client == null) {
			if (image != null) {
				image.close();
			}

			cachedLogoValid = false;
			return;
		}

		TextureManager textureManager = client.getTextureManager();

		if (image == null) {
			cachedLogoValid = false;
			textureManager.release(LOGO_TEXTURE);
			return;
		}

		DynamicTexture texture = null;

		try {
			texture = new DynamicTexture(() -> "VEXORA logo", image);
			textureManager.register(LOGO_TEXTURE, texture);
			cachedLogoValid = true;
		} catch (RuntimeException exception) {
			if (texture != null) {
				texture.close();
			} else {
				image.close();
			}

			cachedLogoValid = false;
			textureManager.release(LOGO_TEXTURE);
		}
	}

	/**
	 * Fits the logo into maxWidth x maxHeight while keeping its aspect ratio.
	 */
	public static LogoSize fitLogo(int maxWidth, int maxHeight) {
		if (maxWidth <= 0 || maxHeight <= 0) {
			return new LogoSize(0, 0);
		}

		double scale = Math.min((double) maxWidth / LOGO_TEXTURE_WIDTH,
				(double) maxHeight / LOGO_TEXTURE_HEIGHT);
		int width = (int) Math.round(LOGO_TEXTURE_WIDTH * scale);
		int height = (int) Math.round(LOGO_TEXTURE_HEIGHT * scale);
		width = Math.max(1, Math.min(maxWidth, width));
		height = Math.max(1, Math.min(maxHeight, height));
		return new LogoSize(width, height);
	}

	/**
	 * Draws the logo at x, y with a size from {@link #fitLogo(int, int)}. Returns
	 * false when nothing was drawn, so the caller can keep its text fallback.
	 */
	public static boolean drawLogo(GuiGraphics graphics, Minecraft client, int x, int y, LogoSize size) {
		if (graphics == null || size == null || !size.visible() || !hasLogo(client)) {
			return false;
		}

		try {
			graphics.blit(RenderPipelines.GUI_TEXTURED, LOGO_TEXTURE, x, y, 0.0F, 0.0F,
					size.width(), size.height(), LOGO_TEXTURE_WIDTH, LOGO_TEXTURE_HEIGHT,
					LOGO_TEXTURE_WIDTH, LOGO_TEXTURE_HEIGHT);
			return true;
		} catch (RuntimeException exception) {
			return false;
		}
	}
}
