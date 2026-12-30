package hu.reelee81.reepdf.mupdf;

import com.artifex.mupdf.fitz.Context;

public final class ObjectReader
{
	public static final int DONE = 0;
	public static final int FAILED = 1;
	public static final int BROKEN = 2;
	public static final int LOCKED = 3;
	public static final int NO_MEMORY = 4;

	public static final int NO_STREAM = -1;
	public static final int LARGE_STREAM = -2;
	public static final int ENCRYPTION_BYTES = 212;

	static {
		Context.init();
	}

	private ObjectReader() {
	}

	public static native long create(long memory);
	public static native int open(long reader, byte[] path, byte[] password);
	public static native int[] pages(long reader);
	public static native int objectCount(long reader);
	public static native int catalog(long reader);
	public static native int loadPage(long reader, int index, byte[] content, long[] sizes);
	public static native int loadObject(long reader, int number, byte[] content, long[] sizes);
	public static native void take(long reader, byte[] content);
	public static native int openStream(long reader, int number, boolean decoded);
	public static native int readStream(long reader, byte[] block);
	public static native int release(long reader);
	public static native int newEncryption(long reader, byte[] password, int permissions, byte[] values);
	public static native byte[] message(long reader);
	public static native long memory(long reader);
	public static native void close(long reader);
}
