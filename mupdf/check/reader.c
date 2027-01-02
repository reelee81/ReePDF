#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#define MOST_ROUNDS 2000
#define MOST_SECONDS 600

static long allocations;
static long refused_at;

static void *counted_malloc(size_t size)
{
	return ++allocations == refused_at ? NULL : malloc(size);
}

static void *counted_realloc(void *old, size_t size)
{
	return ++allocations == refused_at ? NULL : realloc(old, size);
}

#define malloc counted_malloc
#define realloc counted_realloc
#include "../reader/reader.c"
#undef malloc
#undef realloc

typedef struct
{
	const char *result;
	int pages;
	int objects;
	int streams;
	int broken;
	int inherited;
	int64_t bytes;
	size_t most;
	uint64_t hash;
} outcome;

static const char *names[] = { "done", "failed", "broken", "locked", "no memory" };

static void add(outcome *all, const unsigned char *bytes, size_t size)
{
	size_t i;

	for (i = 0; i < size; i++)
		all->hash = (all->hash ^ bytes[i]) * 1099511628211ULL;
	all->bytes += (int64_t)size;
}

static int check(outcome *all, reepdf_reader *reader, reepdf_result result)
{
	if (reepdf_memory(reader) > all->most)
		all->most = reepdf_memory(reader);
	if (result == REEPDF_NO_MEMORY || result == REEPDF_FAILED)
	{
		all->result = names[result];
		return 0;
	}
	if (result == REEPDF_BROKEN)
		all->broken++;
	return 1;
}

static int check_text(const reepdf_object *object)
{
	size_t i;

	for (i = 0; i < object->text_size; i++)
		if (object->text[i] == 0 || object->text[i] >= 0x80 || (object->text[i] < 0x20 && object->text[i] != REEPDF_REFERENCE && object->text[i] != REEPDF_KEY))
			return 0;
	return 1;
}

static int read_all(outcome *all, reepdf_reader *reader, int number, int decoded)
{
	static unsigned char block[REEPDF_KEPT_DATA];
	reepdf_result result = reepdf_open_stream(reader, number, decoded);
	size_t count = 1;

	while (count > 0)
	{
		if (!check(all, reader, result))
			return 0;
		if (result != REEPDF_DONE)
			return 1;
		result = reepdf_read_stream(reader, block, sizeof block, &count);
		add(all, block, count);
	}
	return check(all, reader, result);
}

static int holds(const reepdf_object *object, const char *word)
{
	size_t length = strlen(word), i;

	for (i = 0; i + length <= object->text_size; i++)
		if (!memcmp(object->text + i, word, length))
			return 1;
	return 0;
}

static int is_picture(const reepdf_object *object)
{
	static const char *words[] = { "\x02/Subtype /Image ", "/DCTDecode ", "/DCT ", "/JPXDecode ", "/JBIG2Decode ", "/CCITTFaxDecode ", "/CCF " };
	size_t i;

	for (i = 0; i < sizeof words / sizeof *words; i++)
		if (holds(object, words[i]))
			return 1;
	return 0;
}

static void walk(outcome *all, const char *path, const char *password, size_t memory)
{
	reepdf_reader *reader = reepdf_new_reader(memory);
	reepdf_object object;
	reepdf_result result;
	int i, picture;

	memset(all, 0, sizeof *all);
	all->hash = 14695981039346656037ULL;
	if (!reader)
	{
		all->result = names[REEPDF_NO_MEMORY];
		return;
	}
	result = reepdf_open(reader, path, (const unsigned char *)password, strlen(password));
	all->result = names[result];
	if (result != REEPDF_DONE)
		goto end;
	all->pages = reepdf_page_count(reader);
	for (i = 0; i < all->pages; i++)
	{
		result = reepdf_load_page(reader, i, &object);
		if (!check(all, reader, result))
			goto end;
		if (result == REEPDF_DONE)
		{
			add(all, object.text, object.text_size);
			if (!check_text(&object))
				all->result = "bad text";
		}
		if (i % 100 == 99 && !check(all, reader, reepdf_release(reader)))
			goto end;
	}
	reepdf_catalog_number(reader);
	for (i = 1; i < reepdf_object_count(reader); i++)
	{
		result = reepdf_load_object(reader, i, &object);
		if (!check(all, reader, result))
			goto end;
		if (result == REEPDF_DONE)
		{
			all->objects++;
			add(all, object.text, object.text_size);
			if (!check_text(&object))
				all->result = "bad text";
			if (object.data_size > 0)
				add(all, object.data, (size_t)object.data_size);
			if (object.data_size != REEPDF_NO_STREAM)
			{
				all->streams++;
				picture = is_picture(&object);
				if (object.data_size == REEPDF_LARGE_STREAM && !read_all(all, reader, i, 0))
					goto end;
				if (!picture && !read_all(all, reader, i, 1))
					goto end;
			}
		}
		if (i % 1000 == 999 && !check(all, reader, reepdf_release(reader)))
			goto end;
	}
end:
	reepdf_drop_reader(reader);
}

static int inherits_otherwise(reepdf_reader *reader, int index, fz_buffer *entry)
{
	fz_context *ctx = reader->ctx;
	reepdf_object object;
	int i;

	if (reepdf_load_page(reader, index, &object) != REEPDF_DONE || !holds(&object, "<<"))
		return 0;
	for (i = 0; i < INHERITED; i++)
	{
		pdf_obj *value = pdf_dict_get_inheritable(ctx, reader->pages[index].object, inherited[i]);
		pdf_obj *resolved = pdf_resolve_indirect_chain(ctx, value);
		int found = resolved && !pdf_is_null(ctx, resolved);

		fz_clear_buffer(ctx, entry);
		if (found)
			write_entry(ctx, entry, inherited[i], value, 1);
		else
			fz_append_printf(ctx, entry, "%c/%s ", REEPDF_KEY, pdf_to_name(ctx, inherited[i]));
		if (holds(&object, fz_string_from_buffer(ctx, entry)) != found)
			return 1;
	}
	return 0;
}

static void compare_inherited(outcome *all, const char *path, const char *password, size_t memory)
{
	reepdf_reader *reader = reepdf_new_reader(memory);
	fz_buffer *entry = NULL;
	int i;

	if (!reader)
		return;
	if (reepdf_open(reader, path, (const unsigned char *)password, strlen(password)) == REEPDF_DONE)
	{
		fz_var(entry);
		fz_try(reader->ctx)
		{
			entry = fz_new_buffer(reader->ctx, 256);
			for (i = 0; i < reepdf_page_count(reader); i++)
			{
				all->inherited += inherits_otherwise(reader, i, entry);
				if (i % 100 == 99)
					reepdf_release(reader);
			}
		}
		fz_always(reader->ctx)
			fz_drop_buffer(reader->ctx, entry);
		fz_catch(reader->ctx)
			all->inherited = -1;
	}
	reepdf_drop_reader(reader);
}

static void print(const outcome *all, long at)
{
	printf("{\"result\":\"%s\",\"pages\":%d,\"objects\":%d,\"streams\":%d,\"broken\":%d,\"inherited\":%d,\"bytes\":%lld,\"memory\":%llu,\"hash\":\"%016llx\",\"allocations\":%ld,\"at\":%ld}\n",
		all->result, all->pages, all->objects, all->streams, all->broken, all->inherited, (long long)all->bytes, (unsigned long long)all->most,
		(unsigned long long)all->hash, allocations, at);
}

int main(int argc, char **argv)
{
	const char *password = argc > 3 ? argv[3] : "";
	size_t memory = argc > 4 ? (size_t)strtoull(argv[4], NULL, 10) : (size_t)1 << 30;
	long most, step, at, rounds = MOST_ROUNDS;
	clock_t start = clock();
	double seconds;
	outcome all;

	if (argc < 3 || (strcmp(argv[1], "walk") && strcmp(argv[1], "refuse")))
	{
		fprintf(stderr, "usage: reader walk|refuse in.pdf [password] [memory]\n"
			"walk reads every page and object as the app does, what is no picture decoded too, and prints one line; refuse does it again and\n"
			"again, and refuses the first, the second … allocation (about 2000 of them, or as many as fit into ten minutes, evenly spaced)\n");
		return 2;
	}
	walk(&all, argv[2], password, memory);
	most = allocations;
	if (!strcmp(argv[1], "walk"))
		compare_inherited(&all, argv[2], password, memory);
	allocations = most;
	print(&all, 0);
	if (!strcmp(argv[1], "walk"))
		return 0;
	seconds = (double)(clock() - start) / CLOCKS_PER_SEC;
	if (seconds * MOST_ROUNDS > MOST_SECONDS)
		rounds = (long)(MOST_SECONDS / seconds) + 1;
	step = most / rounds + 1;
	for (at = 1; at <= most; at += step)
	{
		allocations = 0;
		refused_at = at;
		walk(&all, argv[2], password, memory);
		if (strcmp(all.result, names[REEPDF_NO_MEMORY]))
			print(&all, at);
	}
	printf("{\"refused\":%ld}\n", (most + step - 1) / step);
	return 0;
}
