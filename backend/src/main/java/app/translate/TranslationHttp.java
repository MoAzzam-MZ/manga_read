package app.translate;

import java.io.IOException;
import java.util.Map;

/** One POST call to the translation upstream; stubbed in tests like {@code IndexHttp}. */
public interface TranslationHttp {

    record Response(int status, String body) {}

    Response post(String url, Map<String, String> headers, String body) throws IOException;
}
