#include <mupdf/fitz.h>
#include <mupdf/pdf.h>

#include <stdio.h>
#include <string.h>

static void quiet(void *user, const char *message)
{
	(void)user;
	(void)message;
}

static int hex_value(int c)
{
	if (c >= '0' && c <= '9')
		return c - '0';
	if (c >= 'a' && c <= 'f')
		return c - 'a' + 10;
	if (c >= 'A' && c <= 'F')
		return c - 'A' + 10;
	return -1;
}

static int unhex(const char *hex, unsigned char *out, size_t max, size_t *length)
{
	size_t n = 0;

	while (hex[0] && hex[1] && n < max)
	{
		int high = hex_value(hex[0]);
		int low = hex_value(hex[1]);

		if (high < 0 || low < 0)
			return 0;
		out[n++] = (unsigned char)(high * 16 + low);
		hex += 2;
	}
	*length = n;
	return hex[0] == 0;
}

static void page_text(fz_context *ctx, fz_document *doc, char *out, size_t max)
{
	fz_buffer *buf = NULL;

	out[0] = 0;
	fz_var(buf);
	fz_try(ctx)
	{
		unsigned char *data;
		size_t n, i, k = 0;

		buf = fz_new_buffer_from_page_number(ctx, doc, 0, NULL);
		n = fz_buffer_storage(ctx, buf, &data);
		for (i = 0; i < n && k + 1 < max; i++)
			if (data[i] >= 32 && data[i] < 127)
				out[k++] = (char)data[i];
		out[k] = 0;
	}
	fz_always(ctx)
		fz_drop_buffer(ctx, buf);
	fz_catch(ctx)
	{
		snprintf(out, max, "ERROR:%.200s", fz_caught_message(ctx));
		fz_report_error(ctx);
	}
}

static int authenticate(fz_context *ctx, const char *file, const char *mode, const unsigned char *password, size_t length, char *text, size_t max)
{
	fz_document *doc = NULL;
	int access = -1;

	text[0] = 0;
	fz_var(doc);
	fz_var(access);
	fz_try(ctx)
	{
		pdf_document *pdf;

		doc = fz_open_document(ctx, file);
		pdf = pdf_specifics(ctx, doc);
		if (!pdf)
			fz_throw(ctx, FZ_ERROR_GENERIC, "not a PDF");
		if (mode[0] == 't')
			access = pdf_authenticate_password(ctx, pdf, (const char *)password);
		else if (mode[0] == 'z')
			access = pdf_authenticate_password(ctx, pdf, NULL);
#ifdef HAVE_BYTES
		else if (mode[0] == 'b')
			access = pdf_authenticate_password_bytes(ctx, pdf, password, length);
		else if (mode[0] == 'n')
			access = pdf_authenticate_password_bytes(ctx, pdf, NULL, length);
#endif
		else
			access = -2;
		if (access > 0)
			page_text(ctx, doc, text, max);
	}
	fz_always(ctx)
		fz_drop_document(ctx, doc);
	fz_catch(ctx)
	{
		snprintf(text, max, "ERROR:%.200s", fz_caught_message(ctx));
		fz_report_error(ctx);
	}
#ifndef HAVE_BYTES
	(void)length;
#endif
	return access;
}

int main(int argc, char **argv)
{
	fz_context *ctx;
	int i;

	if (argc < 2 || argc % 2 != 0)
	{
		fprintf(stderr, "usage: password file.pdf [mode hex]...\n"
			"modes: t text, z null text"
#ifdef HAVE_BYTES
			", b bytes, n null bytes"
#endif
			"; '-' is the empty password\n");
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
	fz_register_document_handlers(ctx);

	for (i = 2; i + 1 < argc; i += 2)
	{
		const char *mode = argv[i];
		const char *hex = strcmp(argv[i + 1], "-") ? argv[i + 1] : "";
		unsigned char password[1024];
		size_t length;
		char text[256];
		int access;

		if (!unhex(hex, password, sizeof password - 1, &length))
		{
			fprintf(stderr, "bad password hex: %s\n", argv[i + 1]);
			fz_drop_context(ctx);
			return 2;
		}
		password[length] = 0;
		access = authenticate(ctx, argv[1], mode, password, length, text, sizeof text);
		printf("%s %s access=%d text=%s\n", mode, hex[0] ? hex : "-", access, text);
	}
	fz_drop_context(ctx);
	return 0;
}
