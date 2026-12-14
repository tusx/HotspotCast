package dev.hotspotcast;

import android.graphics.SurfaceTexture;
import android.opengl.*;
import android.os.Handler;
import android.os.Looper;
import android.view.Surface;
import java.nio.*;
import java.util.concurrent.atomic.AtomicBoolean;
import static android.opengl.GLES20.*;
import static android.opengl.EGL14.*;

/** Repeat the last frame on still screens so audio and the player's clock keep advancing. */
final class Frames implements AutoCloseable {
    private final EGLDisplay d=eglGetDisplay(EGL_DEFAULT_DISPLAY);
    private final EGLContext context;
    private final EGLSurface window;
    private final SurfaceTexture texture;
    final Surface input;
    private final AtomicBoolean changed=new AtomicBoolean();
    private final float[] matrix=new float[16];
    private final FloatBuffer vertices=ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer();
    private final int transform;
    private long last;
    private int shader(int type,String source){
        int shader=glCreateShader(type);glShaderSource(shader,source);glCompileShader(shader);
        int[] status={0};glGetShaderiv(shader,GL_COMPILE_STATUS,status,0);
        if(status[0]==0)throw new IllegalStateException(glGetShaderInfoLog(shader));
        return shader;
    }
    Frames(Surface target){
        int[] v=new int[2];
        eglInitialize(d,v,0,v,1);
        EGLConfig[] configs=new EGLConfig[1];
        int[] attr={EGL_RED_SIZE,8,EGL_GREEN_SIZE,8,EGL_BLUE_SIZE,8,EGL_RENDERABLE_TYPE,EGL_OPENGL_ES2_BIT,
            EGL_SURFACE_TYPE,EGL_WINDOW_BIT,0x3142,1,EGL_NONE};
        if(!eglChooseConfig(d,attr,0,configs,0,1,v,0)||v[0]==0)throw new IllegalStateException("No recordable display");
        context=eglCreateContext(d,configs[0],EGL_NO_CONTEXT,new int[]{EGL_CONTEXT_CLIENT_VERSION,2,EGL_NONE},0);
        window=eglCreateWindowSurface(d,configs[0],target,new int[]{EGL_NONE},0);
        if(!eglMakeCurrent(d,window,window,context))throw new IllegalStateException("Display unavailable");
        int program=glCreateProgram();
        glAttachShader(program,shader(GL_VERTEX_SHADER,"attribute vec2 p; uniform mat4 m; varying vec2 t; void main(){gl_Position=vec4(p,0.,1.);t=(m*vec4(p*0.5+0.5,0.,1.)).xy;}"));
        glAttachShader(program,shader(GL_FRAGMENT_SHADER,"#extension GL_OES_EGL_image_external : require\nprecision mediump float; uniform samplerExternalOES s; varying vec2 t; void main(){gl_FragColor=texture2D(s,t);}"));
        glLinkProgram(program);glUseProgram(program);
        int loc=glGetAttribLocation(program,"p");
        transform=glGetUniformLocation(program,"m");
        vertices.put(new float[]{-1,-1,1,-1,-1,1,1,1});vertices.rewind();
        glEnableVertexAttribArray(loc);glVertexAttribPointer(loc,2,GL_FLOAT,false,0,vertices);
        glGenTextures(1,v,0);
        int kind=GLES11Ext.GL_TEXTURE_EXTERNAL_OES;
        glBindTexture(kind,v[0]);glTexParameteri(kind,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
        glTexParameteri(kind,GL_TEXTURE_MIN_FILTER,GL_LINEAR);
        glTexParameteri(kind,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE);glTexParameteri(kind,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE);
        texture=new SurfaceTexture(v[0]);texture.setDefaultBufferSize(1280,720);
        texture.setOnFrameAvailableListener(t->changed.set(true),new Handler(Looper.getMainLooper()));
        input=new Surface(texture);glViewport(0,0,1280,720);
    }
    void draw(){
        long now=System.nanoTime();
        if(now-last<33000000L)return;
        if(changed.getAndSet(false)){
            texture.updateTexImage();texture.getTransformMatrix(matrix);
        }else if(last==0||now-last<100000000L)return;
        glUniformMatrix4fv(transform,1,false,matrix,0);glDrawArrays(GL_TRIANGLE_STRIP,0,4);
        EGLExt.eglPresentationTimeANDROID(d,window,now);
        if(!eglSwapBuffers(d,window))throw new IllegalStateException("Lost screen surface");
        last=now;
    }
    public void close(){
        input.release();texture.release();
        eglMakeCurrent(d,EGL_NO_SURFACE,EGL_NO_SURFACE,EGL_NO_CONTEXT);
        eglDestroySurface(d,window);eglDestroyContext(d,context);eglReleaseThread();eglTerminate(d);
    }
}
