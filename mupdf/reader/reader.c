#include "reader.h"

#include <mupdf/fitz.h>
#include <mupdf/pdf.h>

#include <stdlib.h>
#include <string.h>

#ifdef __APPLE__
#include <malloc/malloc.h>
#define usable_size malloc_size
#elif defined(_WIN32)
#include <malloc.h>
#define usable_size _msize
#else
#include <malloc.h>
#define usable_size malloc_usable_size
#endif

#define STORE_BYTES 1048576
#define RELEASE_EVERY 500
#define MOST_NODES 1000000
#define MOST_PASSWORD_BYTES 127

typedef struct
{
	pdf_obj *kids;
	int number;
	int index;
	int count;
} tree_level;

struct reepdf_reader
{
	fz_alloc_context alloc;
	size_t used;
	size_t limit;
	int refused;
	fz_context *ctx;
	pdf_document *doc;
	pdf_obj **pages;
	int page_count;
	int page_capacity;
	fz_buffer *text;
	fz_buffer *data;
	fz_stream *stream;
	char message[256];
};

static void *limited_malloc(void *user, size_t size)
{
	reepdf_reader *reader = user;
	void *block = NULL;

	if (reader->used <= reader->limit && size <= reader->limit - reader->used)
		block = malloc(size);
	if (block)
		reader->used += usable_size(block);
	else
		reader->refused = 1;
	return block;
}

static void limited_free(void *user, void *block)
{
	reepdf_reader *reader = user;

	if (block)
		reader->used -= usable_size(block);
	free(block);
}

static void *limited_realloc(void *user, void *old, size_t size)
{
	reepdf_reader *reader = user;
	size_t before = old ? usable_size(old) : 0;
	size_t others = reader->used - before;
	void *block = NULL;

	if (size == 0)
	{
		limited_free(user, old);
		return NULL;
	}
	if (size <= before || (others <= reader->limit && size <= reader->limit - others))
		block = realloc(old, size);
	if (block)
		reader->used = others + usable_size(block);
	else
		reader->refused = 1;
	return block;
}

static void quiet(void *user, const char *message)
{
	(void)user;
	(void)message;
}

static reepdf_result done(reepdf_reader *reader)
{
	return reader->refused ? REEPDF_NO_MEMORY : REEPDF_DONE;
}

static reepdf_result failure(reepdf_reader *reader)
{
	int code;
	const char *message = fz_convert_error(reader->ctx, &code);

	fz_strlcpy(reader->message, message, sizeof reader->message);
	if (reader->refused)
		return REEPDF_NO_MEMORY;
	return code == FZ_ERROR_SYSTEM ? REEPDF_FAILED : REEPDF_BROKEN;
}

reepdf_reader *reepdf_new_reader(size_t memory)
{
	reepdf_reader *reader = calloc(1, sizeof *reader);

	if (!reader)
		return NULL;
	reader->limit = memory;
	reader->alloc.user = reader;
	reader->alloc.malloc = limited_malloc;
	reader->alloc.realloc = limited_realloc;
	reader->alloc.free = limited_free;
	reader->ctx = fz_new_context(&reader->alloc, NULL, STORE_BYTES);
	if (!reader->ctx || reader->refused)
	{
		fz_drop_context(reader->ctx);
		free(reader);
		return NULL;
	}
	fz_set_error_callback(reader->ctx, quiet, NULL);
	fz_set_warning_callback(reader->ctx, quiet, NULL);
	return reader;
}

static void close_stream(reepdf_reader *reader)
{
	fz_drop_stream(reader->ctx, reader->stream);
	reader->stream = NULL;
}

static void add_page(reepdf_reader *reader, pdf_obj *page)
{
	fz_context *ctx = reader->ctx;

	if (reader->page_count == reader->page_capacity)
	{
		int capacity = reader->page_capacity * 2 + 64;

		reader->pages = fz_realloc_array(ctx, reader->pages, capacity, pdf_obj *);
		reader->page_capacity = capacity;
	}
	reader->pages[reader->page_count++] = pdf_keep_obj(ctx, page);
}

static void drop_pages(reepdf_reader *reader)
{
	while (reader->page_count > 0)
		pdf_drop_obj(reader->ctx, reader->pages[--reader->page_count]);
}

static int is_above(tree_level *levels, int depth, int number)
{
	while (number > 0 && depth > 0)
		if (levels[--depth].number == number)
			return 1;
	return 0;
}

static void find_pages(reepdf_reader *reader)
{
	fz_context *ctx = reader->ctx;
	pdf_obj *node = pdf_dict_getp(ctx, pdf_trailer(ctx, reader->doc), "Root/Pages");
	pdf_obj *held = NULL;
	tree_level *levels = NULL;
	int depth = 0, capacity = 0, visited = 0;
	int most = MOST_NODES + pdf_xref_len(ctx, reader->doc);

	fz_var(held);
	fz_var(levels);
	fz_var(depth);
	fz_try(ctx)
	{
		while (node)
		{
			int number = pdf_to_num(ctx, node);
			pdf_obj *kids;

			held = pdf_keep_obj(ctx, pdf_resolve_indirect_chain(ctx, node));
			kids = pdf_dict_get(ctx, held, PDF_NAME(Kids));
			if (pdf_is_array(ctx, kids))
			{
				if (!is_above(levels, depth, number))
				{
					kids = pdf_resolve_indirect_chain(ctx, kids);
					if (depth == capacity)
					{
						levels = fz_realloc_array(ctx, levels, capacity * 2 + 16, tree_level);
						capacity = capacity * 2 + 16;
					}
					levels[depth].number = number;
					levels[depth].index = 0;
					levels[depth].count = pdf_array_len(ctx, kids);
					levels[depth].kids = pdf_keep_obj(ctx, kids);
					depth++;
				}
			}
			else if (depth > 0 || pdf_name_eq(ctx, pdf_dict_get(ctx, held, PDF_NAME(Type)), PDF_NAME(Page)))
			{
				add_page(reader, node);
			}
			pdf_drop_obj(ctx, held);
			held = NULL;

			if (++visited > most)
				fz_throw(ctx, FZ_ERROR_LIMIT, "too many nodes in the page tree");
			if (visited % RELEASE_EVERY == 0)
				pdf_clear_xref_to_mark(ctx, reader->doc);

			node = NULL;
			while (depth > 0 && !node)
			{
				tree_level *top = &levels[depth - 1];

				if (top->index < top->count)
				{
					node = pdf_array_get(ctx, top->kids, top->index++);
				}
				else
				{
					depth--;
					pdf_drop_obj(ctx, top->kids);
				}
			}
		}
	}
	fz_always(ctx)
	{
		pdf_drop_obj(ctx, held);
		while (depth > 0)
			pdf_drop_obj(ctx, levels[--depth].kids);
		fz_free(ctx, levels);
	}
	fz_catch(ctx)
		fz_rethrow(ctx);
}

reepdf_result reepdf_open(reepdf_reader *reader, const char *path, const unsigned char *password, size_t size)
{
	fz_context *ctx = reader->ctx;
	int locked = 0;

	fz_var(locked);
	reader->refused = 0;
	fz_try(ctx)
	{
		reader->text = fz_new_buffer(ctx, 4096);
		reader->data = fz_new_buffer(ctx, 4096);
		reader->doc = pdf_open_document(ctx, path);
		if (pdf_needs_password(ctx, reader->doc))
			locked = !pdf_authenticate_password_bytes(ctx, reader->doc, password, size);
		if (!locked)
		{
			find_pages(reader);
			if (reader->page_count == 0 && !pdf_was_repaired(ctx, reader->doc))
			{
				pdf_repair_xref(ctx, reader->doc);
				find_pages(reader);
			}
			pdf_clear_xref_to_mark(ctx, reader->doc);
		}
	}
	fz_catch(ctx)
		return failure(reader);
	return locked ? REEPDF_LOCKED : done(reader);
}

int reepdf_page_count(reepdf_reader *reader)
{
	return reader->page_count;
}

int reepdf_page_number(reepdf_reader *reader, int index)
{
	return pdf_to_num(reader->ctx, reader->pages[index]);
}

int reepdf_object_count(reepdf_reader *reader)
{
	return pdf_xref_len(reader->ctx, reader->doc);
}

int reepdf_catalog_number(reepdf_reader *reader)
{
	return pdf_to_num(reader->ctx, pdf_dict_get(reader->ctx, pdf_trailer(reader->ctx, reader->doc), PDF_NAME(Root)));
}

static void write_value(fz_context *ctx, fz_buffer *out, pdf_obj *value, int outermost);

static void write_scalar(fz_context *ctx, fz_buffer *out, pdf_obj *value)
{
	char small[256];
	size_t size;
	char *text = pdf_sprint_obj(ctx, small, sizeof small, &size, value, 1, 1);

	fz_try(ctx)
		fz_append_data(ctx, out, text, size);
	fz_always(ctx)
		if (text != small)
			fz_free(ctx, text);
	fz_catch(ctx)
		fz_rethrow(ctx);
}

static void write_string(fz_context *ctx, fz_buffer *out, pdf_obj *value)
{
	static const char digits[] = "0123456789ABCDEF";
	size_t i, size;
	const unsigned char *bytes = (const unsigned char *)pdf_to_string(ctx, value, &size);

	fz_append_byte(ctx, out, '<');
	for (i = 0; i < size; i++)
	{
		fz_append_byte(ctx, out, digits[bytes[i] >> 4]);
		fz_append_byte(ctx, out, digits[bytes[i] & 15]);
	}
	fz_append_byte(ctx, out, '>');
}

static void write_entry(fz_context *ctx, fz_buffer *out, pdf_obj *key, pdf_obj *value, int outermost)
{
	if (outermost)
		fz_append_byte(ctx, out, REEPDF_KEY);
	write_value(ctx, out, key, 0);
	write_value(ctx, out, value, 0);
}

static void write_value(fz_context *ctx, fz_buffer *out, pdf_obj *value, int outermost)
{
	int i, n;

	if (pdf_is_indirect(ctx, value))
	{
		fz_append_printf(ctx, out, "%c%d 0 R", REEPDF_REFERENCE, pdf_to_num(ctx, value));
	}
	else if (pdf_is_array(ctx, value))
	{
		fz_append_byte(ctx, out, '[');
		n = pdf_array_len(ctx, value);
		for (i = 0; i < n; i++)
		{
			if (i > 0)
				fz_append_byte(ctx, out, ' ');
			write_value(ctx, out, pdf_array_get(ctx, value, i), 0);
		}
		fz_append_byte(ctx, out, ']');
	}
	else if (pdf_is_dict(ctx, value))
	{
		fz_append_string(ctx, out, "<<");
		n = pdf_dict_len(ctx, value);
		for (i = 0; i < n; i++)
			write_entry(ctx, out, pdf_dict_get_key(ctx, value, i), pdf_dict_get_val(ctx, value, i), outermost);
		fz_append_string(ctx, out, ">>");
	}
	else if (pdf_is_string(ctx, value))
	{
		write_string(ctx, out, value);
	}
	else
	{
		write_scalar(ctx, out, value);
		if (pdf_is_name(ctx, value))
			fz_append_byte(ctx, out, ' ');
	}
}

static void start_object(reepdf_reader *reader, reepdf_object *object)
{
	fz_clear_buffer(reader->ctx, reader->text);
	fz_clear_buffer(reader->ctx, reader->data);
	object->data = NULL;
	object->data_size = REEPDF_NO_STREAM;
	object->length = 0;
}

static void finish_object(reepdf_reader *reader, reepdf_object *object)
{
	unsigned char *text;

	object->text_size = fz_buffer_storage(reader->ctx, reader->text, &text);
	object->text = text;
}

reepdf_result reepdf_load_page(reepdf_reader *reader, int index, reepdf_object *object)
{
	fz_context *ctx = reader->ctx;
	pdf_obj *names[] = { PDF_NAME(Resources), PDF_NAME(MediaBox), PDF_NAME(CropBox), PDF_NAME(Rotate) };
	pdf_obj *page = NULL;
	int i, n;

	fz_var(page);
	reader->refused = 0;
	fz_try(ctx)
	{
		start_object(reader, object);
		if (index < 0 || index >= reader->page_count)
			fz_throw(ctx, FZ_ERROR_ARGUMENT, "no page has the index %d", index);
		page = pdf_keep_obj(ctx, pdf_resolve_indirect_chain(ctx, reader->pages[index]));
		if (pdf_is_dict(ctx, page))
		{
			fz_append_string(ctx, reader->text, "<<");
			n = pdf_dict_len(ctx, page);
			for (i = 0; i < n; i++)
				write_entry(ctx, reader->text, pdf_dict_get_key(ctx, page, i), pdf_dict_get_val(ctx, page, i), 1);
			for (i = 0; i < (int)nelem(names); i++)
			{
				pdf_obj *inherited = pdf_dict_get(ctx, page, names[i]) ? NULL : pdf_dict_get_inheritable(ctx, page, names[i]);

				if (inherited)
					write_entry(ctx, reader->text, names[i], inherited, 1);
			}
			fz_append_string(ctx, reader->text, ">>");
		}
		else
		{
			fz_append_string(ctx, reader->text, "null");
		}
		finish_object(reader, object);
	}
	fz_always(ctx)
		pdf_drop_obj(ctx, page);
	fz_catch(ctx)
		return failure(reader);
	return done(reader);
}

static void open_stream(reepdf_reader *reader, int number, int decoded)
{
	close_stream(reader);
	if (decoded)
		reader->stream = pdf_open_stream_number(reader->ctx, reader->doc, number);
	else
		reader->stream = pdf_open_raw_stream_number(reader->ctx, reader->doc, number);
}

static void keep_data(reepdf_reader *reader, int number, reepdf_object *object)
{
	fz_context *ctx = reader->ctx;
	unsigned char *data;
	size_t size;

	open_stream(reader, number, 0);
	fz_resize_buffer(ctx, reader->data, REEPDF_KEPT_DATA + 1);
	fz_buffer_storage(ctx, reader->data, &data);
	size = fz_read(ctx, reader->stream, data, REEPDF_KEPT_DATA + 1);
	close_stream(reader);
	object->data = data;
	object->data_size = size > REEPDF_KEPT_DATA ? REEPDF_LARGE_STREAM : (int64_t)size;
}

reepdf_result reepdf_load_object(reepdf_reader *reader, int number, reepdf_object *object)
{
	fz_context *ctx = reader->ctx;
	pdf_obj *value = NULL;

	fz_var(value);
	reader->refused = 0;
	fz_try(ctx)
	{
		start_object(reader, object);
		value = pdf_load_object(ctx, reader->doc, number);
		if (value)
			write_value(ctx, reader->text, value, 1);
		else
			fz_append_string(ctx, reader->text, "null");
		if (pdf_obj_num_is_stream(ctx, reader->doc, number))
		{
			object->length = pdf_dict_get_int64(ctx, value, PDF_NAME(Length));
			if (object->length > REEPDF_KEPT_DATA)
				object->data_size = REEPDF_LARGE_STREAM;
			else
				keep_data(reader, number, object);
		}
		finish_object(reader, object);
	}
	fz_always(ctx)
		pdf_drop_obj(ctx, value);
	fz_catch(ctx)
	{
		close_stream(reader);
		return failure(reader);
	}
	return done(reader);
}

reepdf_result reepdf_open_stream(reepdf_reader *reader, int number, int decoded)
{
	fz_context *ctx = reader->ctx;

	reader->refused = 0;
	fz_try(ctx)
		open_stream(reader, number, decoded);
	fz_catch(ctx)
		return failure(reader);
	return done(reader);
}

reepdf_result reepdf_read_stream(reepdf_reader *reader, unsigned char *block, size_t size, size_t *count)
{
	fz_context *ctx = reader->ctx;

	reader->refused = 0;
	*count = 0;
	fz_try(ctx)
	{
		if (!reader->stream)
			fz_throw(ctx, FZ_ERROR_SYSTEM, "no stream is open");
		*count = fz_read(ctx, reader->stream, block, size);
		if (*count == 0)
			close_stream(reader);
	}
	fz_catch(ctx)
	{
		close_stream(reader);
		return failure(reader);
	}
	return done(reader);
}

reepdf_result reepdf_release(reepdf_reader *reader)
{
	fz_context *ctx = reader->ctx;

	reader->refused = 0;
	fz_try(ctx)
		pdf_clear_xref_to_mark(ctx, reader->doc);
	fz_catch(ctx)
		return failure(reader);
	return done(reader);
}

reepdf_result reepdf_new_encryption(reepdf_reader *reader, const char *password, int permissions, unsigned char *values)
{
	fz_context *ctx = reader->ctx;
	pdf_crypt *crypt = NULL;
	pdf_obj *id = NULL;
	unsigned int allowed;
	int i;

	fz_var(crypt);
	fz_var(id);
	reader->refused = 0;
	fz_try(ctx)
	{
		if (strlen(password) > MOST_PASSWORD_BYTES)
			fz_throw(ctx, FZ_ERROR_ARGUMENT, "the password is too long");
		id = pdf_new_string(ctx, "", 0);
		crypt = pdf_new_encrypt(ctx, password, password, id, permissions, PDF_ENCRYPT_AES_256);
		memcpy(values, pdf_crypt_key(ctx, crypt), 32);
		memcpy(values + 32, pdf_crypt_owner_password(ctx, crypt), 48);
		memcpy(values + 80, pdf_crypt_user_password(ctx, crypt), 48);
		memcpy(values + 128, pdf_crypt_owner_encryption(ctx, crypt), 32);
		memcpy(values + 160, pdf_crypt_user_encryption(ctx, crypt), 32);
		memcpy(values + 192, pdf_crypt_permissions_encryption(ctx, crypt), 16);
		allowed = (unsigned int)pdf_crypt_permissions(ctx, crypt);
		for (i = 0; i < 4; i++)
			values[208 + i] = (unsigned char)(allowed >> (24 - 8 * i));
	}
	fz_always(ctx)
	{
		pdf_drop_crypt(ctx, crypt);
		pdf_drop_obj(ctx, id);
	}
	fz_catch(ctx)
		return failure(reader);
	return done(reader);
}

const char *reepdf_message(reepdf_reader *reader)
{
	return reader->message;
}

size_t reepdf_memory(reepdf_reader *reader)
{
	return reader->used;
}

void reepdf_drop_reader(reepdf_reader *reader)
{
	fz_context *ctx;

	if (!reader)
		return;
	ctx = reader->ctx;
	close_stream(reader);
	drop_pages(reader);
	fz_free(ctx, reader->pages);
	fz_drop_buffer(ctx, reader->text);
	fz_drop_buffer(ctx, reader->data);
	if (reader->doc)
		pdf_drop_document(ctx, reader->doc);
	fz_drop_context(ctx);
	free(reader);
}
