#include <mupdf/fitz.h>

#include <errno.h>
#include <pthread.h>
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

enum { MODE_RENDER, MODE_PROBE, MODE_ABORT, MODE_COUNT };

typedef struct
{
	int mode;
	int first;
	int last;
	int width;
	float zoom;
	int tile;
	int points;
	const char *save;
} settings;

typedef struct
{
	char text[256];
	double ms;
	int code;
} outcome;

typedef struct
{
	fz_md5 md5;
	fz_md5 lines;
	FILE *file;
} sink;

typedef struct
{
	fz_device super;
	int dct;
	int progressive;
	int jpx;
	int jbig2;
	int shade;
	int icc;
} probe_device;

typedef struct
{
	pthread_mutex_t lock;
	pthread_cond_t wake;
	struct timespec deadline;
	fz_cookie *cookie;
	int done;
	int fired;
	double fired_at;
} watcher;

static int warnings;

static void quiet_error(void *user, const char *message)
{
	(void)user;
	(void)message;
}

static void count_warning(void *user, const char *message)
{
	(void)user;
	(void)message;
	warnings++;
}

static double now_ms(void)
{
	struct timespec ts;

	clock_gettime(CLOCK_MONOTONIC, &ts);
	return (double)ts.tv_sec * 1000.0 + (double)ts.tv_nsec / 1e6;
}

static void json_string(const char *s)
{
	putchar('"');
	for (; *s; s++)
	{
		unsigned char c = (unsigned char)*s;

		if (c == '"' || c == '\\')
			printf("\\%c", c);
		else if (c < 0x20 || c >= 0x7f)
			printf("\\u%04x", c);
		else
			putchar(c);
	}
	putchar('"');
}

static void hex_digest(const unsigned char digest[16], char out[33])
{
	static const char digits[] = "0123456789abcdef";
	int i;

	for (i = 0; i < 16; i++)
	{
		out[2 * i] = digits[digest[i] >> 4];
		out[2 * i + 1] = digits[digest[i] & 15];
	}
	out[32] = 0;
}

static void caught(fz_context *ctx, outcome *o)
{
	o->code = fz_caught(ctx);
	snprintf(o->text, sizeof o->text, "!%.200s", fz_caught_message(ctx));
	if (o->code == FZ_ERROR_ABORT)
		fz_ignore_error(ctx);
	else
		fz_report_error(ctx);
}

static fz_pixmap *draw_area(fz_context *ctx, fz_page *page, fz_matrix ctm, fz_irect area, fz_cookie *cookie)
{
	fz_pixmap *pix = fz_new_pixmap_with_bbox(ctx, fz_device_rgb(ctx), area, NULL, 0);
	fz_device *dev = NULL;

	fz_var(dev);
	fz_try(ctx)
	{
		fz_clear_pixmap_with_value(ctx, pix, 255);
		dev = fz_new_draw_device(ctx, fz_identity, pix);
		fz_run_page(ctx, page, dev, ctm, cookie);
		fz_close_device(ctx, dev);
	}
	fz_always(ctx)
		fz_drop_device(ctx, dev);
	fz_catch(ctx)
	{
		fz_drop_pixmap(ctx, pix);
		fz_rethrow(ctx);
	}
	return pix;
}

static void draw(fz_context *ctx, fz_page *page, fz_matrix ctm, fz_irect area, fz_cookie *cookie, const char *path, outcome *o)
{
	fz_pixmap *pix = NULL;
	double start = now_ms();

	o->code = 0;
	fz_var(pix);
	fz_try(ctx)
	{
		unsigned char digest[16];
		char hex[33];

		pix = draw_area(ctx, page, ctm, area, cookie);
		fz_md5_pixmap(ctx, pix, digest);
		hex_digest(digest, hex);
		if (cookie->errors)
			snprintf(o->text, sizeof o->text, "%dx%d:%s/%d", fz_pixmap_width(ctx, pix), fz_pixmap_height(ctx, pix), hex, cookie->errors);
		else
			snprintf(o->text, sizeof o->text, "%dx%d:%s", fz_pixmap_width(ctx, pix), fz_pixmap_height(ctx, pix), hex);
		if (path)
			fz_save_pixmap_as_pnm(ctx, pix, path);
	}
	fz_always(ctx)
		fz_drop_pixmap(ctx, pix);
	fz_catch(ctx)
		caught(ctx, o);
	o->ms = now_ms() - start;
}

__attribute__((format(printf, 3, 4)))
static void emit(sink *s, int block, const char *format, ...)
{
	char line[1024];
	va_list args;
	int n;

	va_start(args, format);
	n = vsnprintf(line, sizeof line, format, args);
	va_end(args);
	if (n < 0)
		return;
	if ((size_t)n >= sizeof line)
		n = (int)sizeof line - 1;
	fz_md5_update(&s->md5, (const unsigned char *)line, (size_t)n);
	if (!block)
		fz_md5_update(&s->lines, (const unsigned char *)line, (size_t)n);
	if (s->file)
		fwrite(line, 1, (size_t)n, s->file);
}

static void emit_blocks(fz_context *ctx, sink *s, fz_stext_block *block, int depth)
{
	for (; block; block = block->next)
	{
		emit(s, 1, "block %d %d %d %.9g %.9g %.9g %.9g\n", depth, block->type, block->id,
			block->bbox.x0, block->bbox.y0, block->bbox.x1, block->bbox.y1);
		if (block->type == FZ_STEXT_BLOCK_TEXT)
		{
			fz_stext_line *line;

			for (line = block->u.t.first_line; line; line = line->next)
			{
				fz_stext_char *ch;

				emit(s, 0, "line %d %d %.9g %.9g %.9g %.9g %.9g %.9g\n", line->wmode, line->flags,
					line->dir.x, line->dir.y, line->bbox.x0, line->bbox.y0, line->bbox.x1, line->bbox.y1);
				for (ch = line->first_char; ch; ch = ch->next)
					emit(s, 0, "char %d %d %d %08lx %.9g %.9g %.9g %.9g %.9g %.9g %.9g %.9g %.9g %.9g %.9g %s\n",
						ch->c, ch->bidi, ch->flags, (unsigned long)ch->argb, ch->origin.x, ch->origin.y,
						ch->quad.ul.x, ch->quad.ul.y, ch->quad.ur.x, ch->quad.ur.y,
						ch->quad.ll.x, ch->quad.ll.y, ch->quad.lr.x, ch->quad.lr.y,
						ch->size, ch->font ? fz_font_name(ctx, ch->font) : "-");
			}
		}
		else if (block->type == FZ_STEXT_BLOCK_STRUCT && block->u.s.down)
			emit_blocks(ctx, s, block->u.s.down->first_block, depth + 1);
	}
}

static void extract(fz_context *ctx, fz_page *page, const char *path, outcome *o, char lines[33])
{
	fz_stext_page *text = NULL;
	sink s;
	double start = now_ms();

	o->code = 0;
	strcpy(lines, "!");
	fz_md5_init(&s.md5);
	fz_md5_init(&s.lines);
	s.file = path ? fopen(path, "wb") : NULL;
	fz_var(text);
	fz_try(ctx)
	{
		fz_stext_options options;
		unsigned char digest[16];

		fz_parse_stext_options(ctx, &options, NULL);
		text = fz_new_stext_page_from_page(ctx, page, &options);
		emit_blocks(ctx, &s, text->first_block, 0);
		fz_md5_final(&s.md5, digest);
		hex_digest(digest, o->text);
		fz_md5_final(&s.lines, digest);
		hex_digest(digest, lines);
	}
	fz_always(ctx)
		fz_drop_stext_page(ctx, text);
	fz_catch(ctx)
		caught(ctx, o);
	if (s.file)
		fclose(s.file);
	o->ms = now_ms() - start;
}

static fz_irect tile_at(fz_irect page, int size, float fx, float fy)
{
	fz_irect t;
	int col = (int)((float)(page.x1 - page.x0) * fx) / size;
	int row = (int)((float)(page.y1 - page.y0) * fy) / size;

	t.x0 = page.x0 + col * size;
	t.y0 = page.y0 + row * size;
	t.x1 = fz_mini(t.x0 + size, page.x1);
	t.y1 = fz_mini(t.y0 + size, page.y1);
	return t;
}

static fz_matrix fitted(fz_context *ctx, fz_page *page, int width, fz_rect *bounds)
{
	float w, scale;

	*bounds = fz_bound_page(ctx, page);
	w = bounds->x1 - bounds->x0;
	scale = w > 0 ? (float)width / w : 1;
	return fz_scale(scale, scale);
}

static void save_path(char *path, size_t size, const settings *set, int number, const char *what)
{
	if (set->save)
		snprintf(path, size, "%s-p%d-%s", set->save, number, what);
	else
		path[0] = 0;
}

static void render_page(fz_context *ctx, fz_page *page, int number, const settings *set)
{
	fz_rect bounds;
	fz_matrix ctm = fitted(ctx, page, set->width, &bounds);
	fz_matrix zoomed = fz_pre_scale(ctm, set->zoom, set->zoom);
	fz_irect big = fz_round_rect(fz_transform_rect(bounds, zoomed));
	fz_irect tiles[2];
	fz_cookie cookie;
	outcome o;
	char path[4096];
	char lines[33];
	int count = 1, i;

	tiles[0] = tile_at(big, set->tile, 0.5f, 0.5f);
	tiles[1] = tile_at(big, set->tile, 0.25f, 0.25f);
	if (tiles[1].x0 != tiles[0].x0 || tiles[1].y0 != tiles[0].y0)
		count = 2;

	warnings = 0;
	printf("{\"page\":%d", number);

	memset(&cookie, 0, sizeof cookie);
	save_path(path, sizeof path, set, number, "full.pnm");
	draw(ctx, page, ctm, fz_round_rect(fz_transform_rect(bounds, ctm)), &cookie, path[0] ? path : NULL, &o);
	printf(",\"full\":");
	json_string(o.text);
	printf(",\"ms\":%.1f,\"tiles\":[", o.ms);

	for (i = 0; i < count; i++)
	{
		char name[32];

		snprintf(name, sizeof name, "tile%d.pnm", i + 1);
		memset(&cookie, 0, sizeof cookie);
		save_path(path, sizeof path, set, number, name);
		draw(ctx, page, zoomed, tiles[i], &cookie, path[0] ? path : NULL, &o);
		if (i)
			putchar(',');
		json_string(o.text);
	}

	save_path(path, sizeof path, set, number, "text.txt");
	extract(ctx, page, path[0] ? path : NULL, &o, lines);
	printf("],\"text\":");
	json_string(o.text);
	printf(",\"lines\":");
	json_string(lines);
	printf(",\"warnings\":%d}\n", warnings);
}

static int document_icc(fz_colorspace *cs)
{
	while (cs)
	{
		if ((cs->flags & FZ_COLORSPACE_IS_ICC) && !(cs->flags & FZ_COLORSPACE_IS_DEVICE))
			return 1;
		if (cs->type == FZ_COLORSPACE_INDEXED)
			cs = cs->u.indexed.base;
		else if (cs->type == FZ_COLORSPACE_SEPARATION)
			cs = cs->u.separation.base;
		else
			return 0;
	}
	return 0;
}

static int progressive_jpeg(const unsigned char *p, size_t n)
{
	size_t i = 2;

	if (n < 4 || p[0] != 0xff || p[1] != 0xd8)
		return 0;
	while (i + 4 <= n)
	{
		int marker;
		size_t length;

		if (p[i] != 0xff)
			return 0;
		while (i < n && p[i] == 0xff)
			i++;
		if (i + 2 >= n)
			return 0;
		marker = p[i++];
		if (marker == 0x01 || (marker >= 0xd0 && marker <= 0xd8))
			continue;
		if (marker == 0xd9 || marker == 0xda)
			return 0;
		if (marker >= 0xc0 && marker <= 0xcf && marker != 0xc4 && marker != 0xc8 && marker != 0xcc)
			return marker == 0xc2 || marker == 0xc6 || marker == 0xca || marker == 0xce;
		length = (size_t)p[i] << 8 | p[i + 1];
		i += length;
	}
	return 0;
}

static void probe_image(fz_context *ctx, probe_device *dev, fz_image *image)
{
	fz_compressed_buffer *buffer;

	if (!image)
		return;
	buffer = fz_compressed_image_buffer(ctx, image);
	if (buffer)
	{
		if (buffer->params.type == FZ_IMAGE_JPEG)
		{
			dev->dct++;
			if (buffer->buffer && progressive_jpeg(buffer->buffer->data, buffer->buffer->len))
				dev->progressive++;
		}
		else if (buffer->params.type == FZ_IMAGE_JPX)
			dev->jpx++;
		else if (buffer->params.type == FZ_IMAGE_JBIG2)
			dev->jbig2++;
	}
	if (document_icc(image->colorspace))
		dev->icc++;
	probe_image(ctx, dev, image->mask);
}

static void probe_color(fz_device *dev, fz_colorspace *cs)
{
	if (document_icc(cs))
		((probe_device *)dev)->icc++;
}

static void probe_fill_path(fz_context *ctx, fz_device *dev, const fz_path *path, int even_odd, fz_matrix ctm, fz_colorspace *cs, const float *color, float alpha, fz_color_params params)
{
	(void)ctx; (void)path; (void)even_odd; (void)ctm; (void)color; (void)alpha; (void)params;
	probe_color(dev, cs);
}

static void probe_stroke_path(fz_context *ctx, fz_device *dev, const fz_path *path, const fz_stroke_state *stroke, fz_matrix ctm, fz_colorspace *cs, const float *color, float alpha, fz_color_params params)
{
	(void)ctx; (void)path; (void)stroke; (void)ctm; (void)color; (void)alpha; (void)params;
	probe_color(dev, cs);
}

static void probe_fill_text(fz_context *ctx, fz_device *dev, const fz_text *text, fz_matrix ctm, fz_colorspace *cs, const float *color, float alpha, fz_color_params params)
{
	(void)ctx; (void)text; (void)ctm; (void)color; (void)alpha; (void)params;
	probe_color(dev, cs);
}

static void probe_stroke_text(fz_context *ctx, fz_device *dev, const fz_text *text, const fz_stroke_state *stroke, fz_matrix ctm, fz_colorspace *cs, const float *color, float alpha, fz_color_params params)
{
	(void)ctx; (void)text; (void)stroke; (void)ctm; (void)color; (void)alpha; (void)params;
	probe_color(dev, cs);
}

static void probe_fill_shade(fz_context *ctx, fz_device *dev, fz_shade *shade, fz_matrix ctm, float alpha, fz_color_params params)
{
	(void)ctx; (void)ctm; (void)alpha; (void)params;
	((probe_device *)dev)->shade++;
	probe_color(dev, shade->colorspace);
}

static void probe_fill_image(fz_context *ctx, fz_device *dev, fz_image *image, fz_matrix ctm, float alpha, fz_color_params params)
{
	(void)ctm; (void)alpha; (void)params;
	probe_image(ctx, (probe_device *)dev, image);
}

static void probe_fill_image_mask(fz_context *ctx, fz_device *dev, fz_image *image, fz_matrix ctm, fz_colorspace *cs, const float *color, float alpha, fz_color_params params)
{
	(void)ctm; (void)color; (void)alpha; (void)params;
	probe_image(ctx, (probe_device *)dev, image);
	probe_color(dev, cs);
}

static void probe_clip_image_mask(fz_context *ctx, fz_device *dev, fz_image *image, fz_matrix ctm, fz_rect scissor)
{
	(void)ctm; (void)scissor;
	probe_image(ctx, (probe_device *)dev, image);
}

static void probe_page(fz_context *ctx, fz_page *page, int number)
{
	probe_device *dev = NULL;
	probe_device found;
	char error[256] = "";
	double start = now_ms();

	memset(&found, 0, sizeof found);
	fz_var(dev);
	fz_try(ctx)
	{
		dev = fz_new_derived_device(ctx, probe_device);
		dev->super.fill_path = probe_fill_path;
		dev->super.stroke_path = probe_stroke_path;
		dev->super.fill_text = probe_fill_text;
		dev->super.stroke_text = probe_stroke_text;
		dev->super.fill_shade = probe_fill_shade;
		dev->super.fill_image = probe_fill_image;
		dev->super.fill_image_mask = probe_fill_image_mask;
		dev->super.clip_image_mask = probe_clip_image_mask;
		fz_run_page(ctx, page, &dev->super, fz_identity, NULL);
		fz_close_device(ctx, &dev->super);
	}
	fz_always(ctx)
	{
		if (dev)
			found = *dev;
		fz_drop_device(ctx, (fz_device *)dev);
	}
	fz_catch(ctx)
	{
		snprintf(error, sizeof error, "!%.200s", fz_caught_message(ctx));
		fz_report_error(ctx);
	}

	printf("{\"page\":%d,\"dct\":%d,\"progressive\":%d,\"jpx\":%d,\"jbig2\":%d,\"shade\":%d,\"icc\":%d,\"ms\":%.1f",
		number, found.dct, found.progressive, found.jpx, found.jbig2, found.shade, found.icc, now_ms() - start);
	if (error[0])
	{
		printf(",\"error\":");
		json_string(error);
	}
	printf("}\n");
}

static void *watch(void *arg)
{
	watcher *w = arg;

	pthread_mutex_lock(&w->lock);
	while (!w->done)
	{
		if (pthread_cond_timedwait(&w->wake, &w->lock, &w->deadline) == ETIMEDOUT && !w->done)
		{
			w->cookie->abort = 1;
			w->fired = 1;
			w->fired_at = now_ms();
			break;
		}
	}
	pthread_mutex_unlock(&w->lock);
	return NULL;
}

static void aborted_draw(fz_context *ctx, fz_page *page, fz_matrix ctm, fz_irect area, double delay, outcome *o, double *late)
{
	fz_cookie cookie;
	watcher w;
	pthread_condattr_t attr;
	pthread_t thread;
	long long ns;
	double end;

	memset(&cookie, 0, sizeof cookie);
	memset(&w, 0, sizeof w);
	pthread_mutex_init(&w.lock, NULL);
	pthread_condattr_init(&attr);
	pthread_condattr_setclock(&attr, CLOCK_MONOTONIC);
	pthread_cond_init(&w.wake, &attr);
	pthread_condattr_destroy(&attr);
	w.cookie = &cookie;
	clock_gettime(CLOCK_MONOTONIC, &w.deadline);
	ns = (long long)w.deadline.tv_nsec + (long long)(delay * 1e6);
	w.deadline.tv_sec += (time_t)(ns / 1000000000);
	w.deadline.tv_nsec = (long)(ns % 1000000000);
	pthread_create(&thread, NULL, watch, &w);

	draw(ctx, page, ctm, area, &cookie, NULL, o);
	end = now_ms();

	pthread_mutex_lock(&w.lock);
	w.done = 1;
	pthread_cond_signal(&w.wake);
	pthread_mutex_unlock(&w.lock);
	pthread_join(thread, NULL);
	pthread_cond_destroy(&w.wake);
	pthread_mutex_destroy(&w.lock);
	*late = w.fired && w.fired_at <= end ? end - w.fired_at : -1;
}

static void clean(fz_context *ctx)
{
	fz_empty_store(ctx);
	fz_purge_glyph_cache(ctx);
}

static void sweep(fz_context *ctx, fz_page *page, int number, const char *kind, fz_matrix ctm, fz_irect area, int points)
{
	outcome ref, run, again;
	fz_cookie cookie;
	char first_failure[300] = "", first_mismatch[300] = "";
	int k, aborted = 0, failed = 0, mismatched = 0;
	double worst = 0;

	clean(ctx);
	memset(&cookie, 0, sizeof cookie);
	draw(ctx, page, ctm, area, &cookie, NULL, &ref);
	for (k = 1; ref.code == 0 && k <= points; k++)
	{
		double late;

		clean(ctx);
		aborted_draw(ctx, page, ctm, area, ref.ms * k / (points + 1), &run, &late);
		if (late >= 0)
		{
			aborted++;
			if (late > worst)
				worst = late;
		}
		if (run.code && run.code != FZ_ERROR_ABORT)
		{
			failed++;
			if (!first_failure[0])
				snprintf(first_failure, sizeof first_failure, "%d:%s", k, run.text);
		}
		memset(&cookie, 0, sizeof cookie);
		draw(ctx, page, ctm, area, &cookie, NULL, &again);
		if (strcmp(again.text, ref.text))
		{
			mismatched++;
			if (!first_mismatch[0])
				snprintf(first_mismatch, sizeof first_mismatch, "%d:%s", k, again.text);
		}
	}

	printf("{\"page\":%d,\"kind\":", number);
	json_string(kind);
	printf(",\"ref\":");
	json_string(ref.text);
	printf(",\"ms\":%.1f,\"points\":%d,\"aborted\":%d,\"failed\":%d,\"mismatch\":%d,\"worst_ms\":%.1f",
		ref.ms, ref.code ? 0 : points, aborted, failed, mismatched, worst);
	if (first_failure[0])
	{
		printf(",\"first_failure\":");
		json_string(first_failure);
	}
	if (first_mismatch[0])
	{
		printf(",\"first_mismatch\":");
		json_string(first_mismatch);
	}
	printf("}\n");
	fflush(stdout);
}

static void abort_page(fz_context *ctx, fz_page *page, int number, const settings *set)
{
	fz_rect bounds;
	fz_matrix ctm = fitted(ctx, page, set->width, &bounds);
	fz_matrix zoomed = fz_pre_scale(ctm, set->zoom, set->zoom);
	fz_irect big = fz_round_rect(fz_transform_rect(bounds, zoomed));

	sweep(ctx, page, number, "full", ctm, fz_round_rect(fz_transform_rect(bounds, ctm)), set->points);
	sweep(ctx, page, number, "tile", zoomed, tile_at(big, set->tile, 0.5f, 0.5f), set->points);
}

static void one_page(fz_context *ctx, fz_document *doc, int number, const settings *set)
{
	fz_page *page = NULL;
	char error[256] = "";

	fz_var(page);
	fz_try(ctx)
		page = fz_load_page(ctx, doc, number - 1);
	fz_catch(ctx)
	{
		snprintf(error, sizeof error, "!%.200s", fz_caught_message(ctx));
		fz_report_error(ctx);
	}

	if (!page)
	{
		printf("{\"page\":%d,\"error\":", number);
		json_string(error);
		printf("}\n");
	}
	else if (set->mode == MODE_PROBE)
		probe_page(ctx, page, number);
	else if (set->mode == MODE_ABORT)
		abort_page(ctx, page, number, set);
	else
		render_page(ctx, page, number, set);
	fflush(stdout);
	fz_drop_page(ctx, page);
}

static int usage(void)
{
	fprintf(stderr,
		"usage: render [-m render|probe|abort|count] [-p first[-last]] [-w width] [-z zoom]\n"
		"              [-t tile] [-n points] [-o prefix] file.pdf\n");
	return 2;
}

static const char *parse(int argc, char **argv, settings *set)
{
	int i;

	for (i = 1; i + 1 < argc && argv[i][0] == '-'; i += 2)
	{
		const char *value = argv[i + 1];

		if (!strcmp(argv[i], "-m"))
		{
			if (!strcmp(value, "render"))
				set->mode = MODE_RENDER;
			else if (!strcmp(value, "probe"))
				set->mode = MODE_PROBE;
			else if (!strcmp(value, "abort"))
				set->mode = MODE_ABORT;
			else if (!strcmp(value, "count"))
				set->mode = MODE_COUNT;
			else
				return NULL;
		}
		else if (!strcmp(argv[i], "-p"))
		{
			const char *dash = strchr(value, '-');

			set->first = atoi(value);
			set->last = dash ? atoi(dash + 1) : set->first;
		}
		else if (!strcmp(argv[i], "-w"))
			set->width = atoi(value);
		else if (!strcmp(argv[i], "-z"))
			set->zoom = (float)atof(value);
		else if (!strcmp(argv[i], "-t"))
			set->tile = atoi(value);
		else if (!strcmp(argv[i], "-n"))
			set->points = atoi(value);
		else if (!strcmp(argv[i], "-o"))
			set->save = value;
		else
			return NULL;
	}
	if (i != argc - 1 || set->first < 1 || set->width < 1 || set->zoom <= 0 || set->tile < 1 || set->points < 1)
		return NULL;
	return argv[i];
}

int main(int argc, char **argv)
{
	settings set = { .mode = MODE_RENDER, .first = 1, .last = 0, .width = 1080, .zoom = 3, .tile = 512, .points = 40, .save = NULL };
	const char *file = parse(argc, argv, &set);
	fz_context *ctx;
	fz_document *doc = NULL;
	char error[256] = "";
	int count = 0;

	if (!file)
		return usage();

	ctx = fz_new_context(NULL, NULL, FZ_STORE_DEFAULT);
	if (!ctx)
	{
		fprintf(stderr, "cannot create a context\n");
		return 1;
	}
	fz_set_error_callback(ctx, quiet_error, NULL);
	fz_set_warning_callback(ctx, count_warning, NULL);

	fz_var(doc);
	fz_var(count);
	fz_try(ctx)
	{
		fz_register_document_handlers(ctx);
		doc = fz_open_document(ctx, file);
		if (fz_needs_password(ctx, doc) && !fz_authenticate_password(ctx, doc, ""))
			fz_throw(ctx, FZ_ERROR_GENERIC, "needs a password");
		count = fz_count_pages(ctx, doc);
	}
	fz_catch(ctx)
	{
		snprintf(error, sizeof error, "!%.200s", fz_caught_message(ctx));
		fz_report_error(ctx);
	}

	if (error[0])
	{
		printf("{\"error\":");
		json_string(error);
		printf("}\n");
	}
	else if (set.mode == MODE_COUNT)
		printf("{\"pages\":%d}\n", count);
	else
	{
		int last = set.last ? fz_mini(set.last, count) : count;
		int number;

		for (number = set.first; number <= last; number++)
			one_page(ctx, doc, number, &set);
	}

	fz_drop_document(ctx, doc);
	fz_drop_context(ctx);
	return 0;
}
