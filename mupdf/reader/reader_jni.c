#include "reader.h"

#include <jni.h>
#include <stdlib.h>
#include <string.h>

#define FUN(NAME) Java_hu_reelee81_reepdf_mupdf_ObjectReader_ ## NAME
#define BLOCK_BYTES 65536

typedef struct
{
	reepdf_reader *reader;
	reepdf_object object;
	unsigned char block[BLOCK_BYTES];
} handle;

static handle *of(jlong pointer)
{
	return (handle *)(intptr_t)pointer;
}

static char *copied(JNIEnv *env, jbyteArray bytes, size_t *size)
{
	jsize length = bytes ? (*env)->GetArrayLength(env, bytes) : 0;
	char *copy = malloc((size_t)length + 1);

	if (copy)
	{
		if (length > 0)
			(*env)->GetByteArrayRegion(env, bytes, 0, length, (jbyte *)copy);
		copy[length] = 0;
		if (size)
			*size = (size_t)length;
	}
	return copy;
}

static void give(JNIEnv *env, handle *h, jbyteArray content)
{
	jsize text = (jsize)h->object.text_size;
	jsize data = h->object.data_size > 0 ? (jsize)h->object.data_size : 0;

	if ((int64_t)text + data > (*env)->GetArrayLength(env, content))
		return;
	(*env)->SetByteArrayRegion(env, content, 0, text, (const jbyte *)h->object.text);
	if (data > 0)
		(*env)->SetByteArrayRegion(env, content, text, data, (const jbyte *)h->object.data);
}

JNIEXPORT jlong JNICALL FUN(create)(JNIEnv *env, jclass cls, jlong memory)
{
	handle *h = calloc(1, sizeof *h);

	(void)env;
	(void)cls;
	if (!h)
		return 0;
	h->reader = reepdf_new_reader((size_t)memory);
	if (!h->reader)
	{
		free(h);
		return 0;
	}
	return (jlong)(intptr_t)h;
}

JNIEXPORT jint JNICALL FUN(open)(JNIEnv *env, jclass cls, jlong pointer, jbyteArray path, jbyteArray password)
{
	size_t size = 0;
	char *name = copied(env, path, NULL);
	char *secret = copied(env, password, &size);
	jint result = REEPDF_NO_MEMORY;

	(void)cls;
	if (name && secret)
		result = reepdf_open(of(pointer)->reader, name, (const unsigned char *)secret, size);
	free(name);
	free(secret);
	return result;
}

JNIEXPORT jintArray JNICALL FUN(pages)(JNIEnv *env, jclass cls, jlong pointer)
{
	reepdf_reader *reader = of(pointer)->reader;
	jint i, count = reepdf_page_count(reader);
	jintArray numbers = (*env)->NewIntArray(env, count);

	(void)cls;
	for (i = 0; numbers && i < count; i++)
	{
		jint number = reepdf_page_number(reader, i);

		(*env)->SetIntArrayRegion(env, numbers, i, 1, &number);
	}
	return numbers;
}

JNIEXPORT jint JNICALL FUN(objectCount)(JNIEnv *env, jclass cls, jlong pointer)
{
	(void)env;
	(void)cls;
	return reepdf_object_count(of(pointer)->reader);
}

JNIEXPORT jint JNICALL FUN(catalog)(JNIEnv *env, jclass cls, jlong pointer)
{
	(void)env;
	(void)cls;
	return reepdf_catalog_number(of(pointer)->reader);
}

static jint loaded(JNIEnv *env, handle *h, reepdf_result result, jbyteArray content, jlongArray sizes)
{
	jlong values[3];

	if (result != REEPDF_DONE)
		return result;
	values[0] = (jlong)h->object.text_size;
	values[1] = h->object.data_size;
	values[2] = h->object.length;
	(*env)->SetLongArrayRegion(env, sizes, 0, 3, values);
	give(env, h, content);
	return REEPDF_DONE;
}

JNIEXPORT jint JNICALL FUN(loadPage)(JNIEnv *env, jclass cls, jlong pointer, jint index, jbyteArray content, jlongArray sizes)
{
	handle *h = of(pointer);

	(void)cls;
	return loaded(env, h, reepdf_load_page(h->reader, index, &h->object), content, sizes);
}

JNIEXPORT jint JNICALL FUN(loadObject)(JNIEnv *env, jclass cls, jlong pointer, jint number, jbyteArray content, jlongArray sizes)
{
	handle *h = of(pointer);

	(void)cls;
	return loaded(env, h, reepdf_load_object(h->reader, number, &h->object), content, sizes);
}

JNIEXPORT void JNICALL FUN(take)(JNIEnv *env, jclass cls, jlong pointer, jbyteArray content)
{
	(void)cls;
	give(env, of(pointer), content);
}

JNIEXPORT jint JNICALL FUN(openStream)(JNIEnv *env, jclass cls, jlong pointer, jint number, jboolean decoded)
{
	(void)env;
	(void)cls;
	return reepdf_open_stream(of(pointer)->reader, number, decoded);
}

JNIEXPORT jint JNICALL FUN(readStream)(JNIEnv *env, jclass cls, jlong pointer, jbyteArray block)
{
	handle *h = of(pointer);
	jsize size = (*env)->GetArrayLength(env, block);
	size_t count = 0;
	reepdf_result result = reepdf_read_stream(h->reader, h->block, size < BLOCK_BYTES ? (size_t)size : BLOCK_BYTES, &count);

	(void)cls;
	if (result != REEPDF_DONE)
		return -(jint)result;
	(*env)->SetByteArrayRegion(env, block, 0, (jsize)count, (const jbyte *)h->block);
	return (jint)count;
}

JNIEXPORT jint JNICALL FUN(release)(JNIEnv *env, jclass cls, jlong pointer)
{
	(void)env;
	(void)cls;
	return reepdf_release(of(pointer)->reader);
}

JNIEXPORT jint JNICALL FUN(newEncryption)(JNIEnv *env, jclass cls, jlong pointer, jbyteArray password, jint permissions, jbyteArray values)
{
	unsigned char all[REEPDF_ENCRYPTION_BYTES];
	char *secret = copied(env, password, NULL);
	jint result = REEPDF_NO_MEMORY;

	(void)cls;
	if (secret)
		result = reepdf_new_encryption(of(pointer)->reader, secret, permissions, all);
	free(secret);
	if (result == REEPDF_DONE)
		(*env)->SetByteArrayRegion(env, values, 0, REEPDF_ENCRYPTION_BYTES, (const jbyte *)all);
	return result;
}

JNIEXPORT jbyteArray JNICALL FUN(message)(JNIEnv *env, jclass cls, jlong pointer)
{
	const char *message = reepdf_message(of(pointer)->reader);
	jsize size = (jsize)strlen(message);
	jbyteArray bytes = (*env)->NewByteArray(env, size);

	(void)cls;
	if (bytes)
		(*env)->SetByteArrayRegion(env, bytes, 0, size, (const jbyte *)message);
	return bytes;
}

JNIEXPORT jlong JNICALL FUN(memory)(JNIEnv *env, jclass cls, jlong pointer)
{
	(void)env;
	(void)cls;
	return (jlong)reepdf_memory(of(pointer)->reader);
}

JNIEXPORT void JNICALL FUN(close)(JNIEnv *env, jclass cls, jlong pointer)
{
	handle *h = of(pointer);

	(void)env;
	(void)cls;
	reepdf_drop_reader(h->reader);
	free(h);
}
