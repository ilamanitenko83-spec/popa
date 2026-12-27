package visuals;

import java.util.Arrays;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/** четырёхугольники в мире, которые рисуются одним вызовом; координаты хранятся относительно камеры */
class Batch {
    private float[] pos = new float[3 * 4096];
    private int[] col = new int[4096];
    private int n;

    void vertex(Vec3 p, int argb) {
        if (n == col.length) { pos = Arrays.copyOf(pos, pos.length * 2); col = Arrays.copyOf(col, n * 2); }
        // вычитание в double: на больших координатах эффекты не дрожат
        pos[n * 3] = (float) (p.x - World.cam.x);
        pos[n * 3 + 1] = (float) (p.y - World.cam.y);
        pos[n * 3 + 2] = (float) (p.z - World.cam.z);
        col[n++] = argb;
    }

    void quad(Vec3 a, Vec3 b, Vec3 c, Vec3 d, int ca, int cb, int cc, int cd) {
        if ((ca | cb | cc | cd) >>> 24 == 0) return;
        vertex(a, ca); vertex(b, cb); vertex(c, cc); vertex(d, cd);
    }

    void draw(Matrix4f mat, boolean additive) {
        if (n == 0) return;
        BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        for (int i = 0; i < n; i++) b.addVertex(mat, pos[i * 3], pos[i * 3 + 1], pos[i * 3 + 2]).setColor(col[i]);
        n = 0;
        RenderSystem.enableBlend();
        if (additive) RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
        else RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.enableDepthTest(); // сквозь стены ничего не видно
        RenderSystem.depthMask(false);
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        RenderSystem.setShaderColor(1, 1, 1, 1);
        BufferUploader.drawWithShader(b.buildOrThrow());
        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
    }
}
