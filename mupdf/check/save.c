#include <mupdf/fitz.h>
#include <mupdf/pdf.h>

#include <stdio.h>

static const char *inherited_field_keys[] = { "FT", "Ff", "V", "DV", "DA", "Q", "MaxLen", "Opt", "I", "TI", "DS", "RV" };
static const char *detached_keys[] = { "P", "Parent", "Popup", "IRT" };

static void quiet(void *user, const char *message)
{
	(void)user;
	(void)message;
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

static void ensure_media_box(fz_context *ctx, pdf_document *doc, int index)
{
	pdf_obj *page = pdf_lookup_page_obj(ctx, doc, index);
	pdf_obj *box = pdf_dict_get_inheritable(ctx, page, PDF_NAME(MediaBox));

	if (pdf_is_array(ctx, box) && pdf_array_len(ctx, box) >= 4)
		return;
	pdf_dict_put_rect(ctx, page, PDF_NAME(MediaBox), fz_make_rect(0, 0, 612, 792));
}

static void detach(fz_context *ctx, pdf_obj *annot)
{
	size_t i;

	if (pdf_name_eq(ctx, pdf_dict_get(ctx, annot, PDF_NAME(Subtype)), PDF_NAME(Widget)))
	{
		for (i = 0; i < nelem(inherited_field_keys); i++)
		{
			pdf_obj *value = pdf_dict_gets_inheritable(ctx, annot, inherited_field_keys[i]);

			if (value)
				pdf_dict_puts(ctx, annot, inherited_field_keys[i], value);
		}
	}
	for (i = 0; i < nelem(detached_keys); i++)
		pdf_dict_dels(ctx, annot, detached_keys[i]);
}

static void copy_annotations(fz_context *ctx, pdf_graft_map *map, pdf_document *source, int from, pdf_document *target, int to)
{
	pdf_obj *page = pdf_keep_obj(ctx, pdf_lookup_page_obj(ctx, source, from));
	pdf_obj *annots = NULL;
	pdf_obj *copied = NULL;
	int i, n;

	fz_var(annots);
	fz_var(copied);
	fz_try(ctx)
	{
		annots = pdf_keep_obj(ctx, pdf_dict_get(ctx, page, PDF_NAME(Annots)));
		n = pdf_is_array(ctx, annots) ? pdf_array_len(ctx, annots) : 0;
		for (i = 0; i < n; i++)
		{
			pdf_obj *annot = pdf_array_get(ctx, annots, i);

			if (pdf_is_dict(ctx, annot))
				detach(ctx, annot);
		}
		if (n > 0)
		{
			copied = pdf_graft_mapped_object(ctx, map, annots);
			pdf_dict_put(ctx, pdf_lookup_page_obj(ctx, target, to), PDF_NAME(Annots), copied);
		}
	}
	fz_always(ctx)
	{
		pdf_drop_obj(ctx, copied);
		pdf_drop_obj(ctx, annots);
		pdf_drop_obj(ctx, page);
	}
	fz_catch(ctx)
		fz_rethrow(ctx);
}

static void copy_page(fz_context *ctx, pdf_graft_map *map, pdf_document *source, int from, pdf_document *target, int to, int *lost)
{
	pdf_graft_mapped_page(ctx, map, to, source, from);
	fz_try(ctx)
		ensure_media_box(ctx, target, to);
	fz_catch(ctx)
	{
		fz_rethrow_if(ctx, FZ_ERROR_SYSTEM);
		fz_report_error(ctx);
	}
	fz_try(ctx)
		copy_annotations(ctx, map, source, from, target, to);
	fz_catch(ctx)
	{
		fz_rethrow_if(ctx, FZ_ERROR_SYSTEM);
		fz_report_error(ctx);
		(*lost)++;
	}
}

int main(int argc, char **argv)
{
	const char *options = argc == 4 ? argv[3] : "decompress,compress";
	fz_context *ctx;
	pdf_document *source = NULL;
	pdf_document *target = NULL;
	pdf_graft_map *map = NULL;
	char error[256] = "";
	int pages = 0, grafted = 0, lost = 0, i;

	if (argc < 3 || argc > 4)
	{
		fprintf(stderr, "usage: save in.pdf out.pdf [options]\n"
			"copies every page and its annotations into a new document and saves it, as the app repairs a file;\n"
			"the options default to decompress,compress\n");
		return 2;
	}
	ctx = fz_new_context(NULL, NULL, FZ_STORE_DEFAULT);
	if (!ctx)
	{
		fprintf(stderr, "cannot create a context\n");
		return 1;
	}
	fz_set_error_callback(ctx, quiet, NULL);
	fz_set_warning_callback(ctx, quiet, NULL);

	fz_var(options);
	fz_var(source);
	fz_var(target);
	fz_var(map);
	fz_var(pages);
	fz_var(grafted);
	fz_var(lost);
	fz_var(i);
	fz_try(ctx)
	{
		pdf_write_options opts;

		source = pdf_open_document(ctx, argv[1]);
		pages = pdf_count_pages(ctx, source);
		target = pdf_create_document(ctx);
		map = pdf_new_graft_map(ctx, target);
		for (i = 0; i < pages; i++)
		{
			fz_try(ctx)
			{
				copy_page(ctx, map, source, i, target, grafted, &lost);
				grafted++;
			}
			fz_catch(ctx)
			{
				fz_rethrow_if(ctx, FZ_ERROR_SYSTEM);
				fz_report_error(ctx);
			}
		}
		if (grafted == 0)
			fz_throw(ctx, FZ_ERROR_GENERIC, "no page could be copied");
		pdf_parse_write_options(ctx, &opts, options);
		pdf_save_document(ctx, target, argv[2], &opts);
	}
	fz_always(ctx)
	{
		pdf_drop_graft_map(ctx, map);
		pdf_drop_document(ctx, target);
		pdf_drop_document(ctx, source);
	}
	fz_catch(ctx)
	{
		snprintf(error, sizeof error, "!%.200s", fz_caught_message(ctx));
		fz_report_error(ctx);
	}

	printf("{\"pages\":%d,\"grafted\":%d,\"annotations_lost\":%d,\"saved\":%s", pages, grafted, lost,
		error[0] ? "false" : "true");
	if (error[0])
	{
		printf(",\"error\":");
		json_string(error);
	}
	printf("}\n");
	fz_drop_context(ctx);
	return 0;
}
