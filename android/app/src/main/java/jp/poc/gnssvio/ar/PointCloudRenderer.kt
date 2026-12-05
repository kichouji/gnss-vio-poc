package jp.poc.gnssvio.ar

import android.opengl.GLES20
import com.google.ar.core.PointCloud

/** VIO が追跡している特徴点を光る点として重ねる */
class PointCloudRenderer {
    private var program = 0
    private var aPos = 0
    private var uMvp = 0

    fun createOnGlThread() {
        program = GlUtil.program(VS, FS)
        aPos = GLES20.glGetAttribLocation(program, "a_Position")
        uMvp = GLES20.glGetUniformLocation(program, "u_Mvp")
    }

    /** @return 描画した点数 */
    fun draw(cloud: PointCloud, mvp: FloatArray): Int {
        val buf = cloud.points
        val n = buf.remaining() / 4
        if (n == 0) return 0
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
        GLES20.glUseProgram(program)
        GLES20.glUniformMatrix4fv(uMvp, 1, false, mvp, 0)
        GLES20.glVertexAttribPointer(aPos, 4, GLES20.GL_FLOAT, false, 16, buf)
        GLES20.glEnableVertexAttribArray(aPos)
        GLES20.glDrawArrays(GLES20.GL_POINTS, 0, n)
        GLES20.glDisableVertexAttribArray(aPos)
        GLES20.glDisable(GLES20.GL_BLEND)
        return n
    }

    private companion object {
        const val VS = """
uniform mat4 u_Mvp;
attribute vec4 a_Position;
varying float v_Conf;
void main() {
  gl_Position = u_Mvp * vec4(a_Position.xyz, 1.0);
  gl_PointSize = 9.0;
  v_Conf = a_Position.w;
}"""
        const val FS = """
precision mediump float;
varying float v_Conf;
void main() {
  vec2 d = gl_PointCoord - vec2(0.5);
  float r = length(d);
  if (r > 0.5) discard;
  float core = smoothstep(0.5, 0.0, r);
  vec3 col = mix(vec3(0.55, 0.49, 1.0), vec3(0.31, 0.94, 1.0), clamp(v_Conf, 0.0, 1.0));
  gl_FragColor = vec4(col, core * 0.9);
}"""
    }
}
