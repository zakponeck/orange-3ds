package com.zakponeck.orange3ds;
import android.view.Surface;
public class Native {
    static { System.loadLibrary("orange"); }
    public static native boolean start(Surface surface, String corePath, String romPath,
                                       String systemDir, String saveDir, int resW, int resH, int profile);
    public static native void stop();
    // La Surface puede destruirse y recrearse (inicio/recientes) sin reiniciar el juego.
    public static native void attachSurface(Surface surface);
    public static native void detachSurface();
    public static native void setPaused(boolean paused);
    public static native int status();
    public static native int sampleRate();
    public static native int drainAudio(short[] out);
    public static native void clearAudio();
    public static native void setButton(int id, boolean pressed);
    public static native void setAnalog(int x, int y);
    public static native void setAnalogRight(int x, int y);
    public static native void setPointer(int x, int y, boolean pressed);
    public static native void reset();
    // Captura del fotograma actual: RGBA resW x resH, o null si no hay.
    public static native byte[] captureFrame();
    public static native int captureWidth();
    public static native int captureHeight();
    public static native byte[] serialize();
    public static native boolean unserialize(byte[] data);
    // IDs libretro que Azahar mapea a 3DS: A=8 B=0 X=9 Y=1 L=10 R=11 ZL=12 ZR=13
    public static final int B=0,Y=1,SELECT=2,START=3,UP=4,DOWN=5,LEFT=6,RIGHT=7,A=8,X=9,L=10,R=11,L2=12,R2=13,L3=14,R3=15;
}
