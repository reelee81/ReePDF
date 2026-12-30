#ifndef REEPDF_READER_H
#define REEPDF_READER_H

#include <stddef.h>
#include <stdint.h>

#define REEPDF_REFERENCE 1
#define REEPDF_KEY 2
#define REEPDF_KEPT_DATA 65536
#define REEPDF_NO_STREAM -1
#define REEPDF_LARGE_STREAM -2
#define REEPDF_ENCRYPTION_BYTES 212

typedef struct reepdf_reader reepdf_reader;

typedef enum
{
	REEPDF_DONE,
	REEPDF_FAILED,
	REEPDF_BROKEN,
	REEPDF_LOCKED,
	REEPDF_NO_MEMORY
} reepdf_result;

typedef struct
{
	const unsigned char *text;
	size_t text_size;
	const unsigned char *data;
	int64_t data_size;
	int64_t length;
} reepdf_object;

reepdf_reader *reepdf_new_reader(size_t memory);
reepdf_result reepdf_open(reepdf_reader *reader, const char *path, const unsigned char *password, size_t size);
int reepdf_page_count(reepdf_reader *reader);
int reepdf_page_number(reepdf_reader *reader, int index);
int reepdf_object_count(reepdf_reader *reader);
int reepdf_catalog_number(reepdf_reader *reader);
reepdf_result reepdf_load_page(reepdf_reader *reader, int index, reepdf_object *object);
reepdf_result reepdf_load_object(reepdf_reader *reader, int number, reepdf_object *object);
reepdf_result reepdf_open_stream(reepdf_reader *reader, int number, int decoded);
reepdf_result reepdf_read_stream(reepdf_reader *reader, unsigned char *block, size_t size, size_t *count);
reepdf_result reepdf_release(reepdf_reader *reader);
reepdf_result reepdf_new_encryption(reepdf_reader *reader, const char *password, int permissions, unsigned char *values);
const char *reepdf_message(reepdf_reader *reader);
size_t reepdf_memory(reepdf_reader *reader);
void reepdf_drop_reader(reepdf_reader *reader);

#endif
