package com.reisarthurdev.karaokez.ytplugin;

import com.reisarthurdev.karaokez.ytapi.AudioStreamInfo;
import com.reisarthurdev.karaokez.ytapi.BackendException;
import com.reisarthurdev.karaokez.ytapi.HttpExecutor;
import com.reisarthurdev.karaokez.ytapi.HttpResult;
import com.reisarthurdev.karaokez.ytapi.SearchPage;
import com.reisarthurdev.karaokez.ytapi.SongItem;
import com.reisarthurdev.karaokez.ytapi.YouTubeBackend;

import org.schabi.newpipe.extractor.Image;
import org.schabi.newpipe.extractor.InfoItem;
import org.schabi.newpipe.extractor.ListExtractor;
import org.schabi.newpipe.extractor.MediaFormat;
import org.schabi.newpipe.extractor.NewPipe;
import org.schabi.newpipe.extractor.Page;
import org.schabi.newpipe.extractor.ServiceList;
import org.schabi.newpipe.extractor.StreamingService;
import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.downloader.Request;
import org.schabi.newpipe.extractor.downloader.Response;
import org.schabi.newpipe.extractor.exceptions.AgeRestrictedContentException;
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException;
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException;
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler;
import org.schabi.newpipe.extractor.localization.ContentCountry;
import org.schabi.newpipe.extractor.localization.Localization;
import org.schabi.newpipe.extractor.search.SearchInfo;
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper;
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory;
import org.schabi.newpipe.extractor.stream.AudioStream;
import org.schabi.newpipe.extractor.stream.AudioTrackType;
import org.schabi.newpipe.extractor.stream.DeliveryMethod;
import org.schabi.newpipe.extractor.stream.StreamInfo;
import org.schabi.newpipe.extractor.stream.StreamInfoItem;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Implementação do {@link YouTubeBackend} com o NewPipeExtractor (API interna do YouTube /
 * YouTube Music). O app instancia esta classe por reflexão; o nome não pode mudar.
 */
public final class NewPipeBackend implements YouTubeBackend {
    /** User-Agent de navegador para as requisições de API (o mesmo do app NewPipe). */
    private static final String BROWSER_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:128.0) Gecko/20100101 Firefox/128.0";

    private final StreamingService service = ServiceList.YouTube;

    @Override
    public int apiVersion() {
        return API_VERSION;
    }

    @Override
    public String extractorVersion() {
        return BuildConfig.EXTRACTOR_VERSION;
    }

    @Override
    public void init(HttpExecutor http, String language, String country) {
        NewPipe.init(new ExecutorDownloader(http), new Localization(language, country), new ContentCountry(country));
    }

    @Override
    public SearchPage search(String query, boolean musicSongs, Object nextPage) throws Exception {
        String filter = musicSongs ? YoutubeSearchQueryHandlerFactory.MUSIC_SONGS : YoutubeSearchQueryHandlerFactory.VIDEOS;
        try {
            SearchQueryHandler handler = service.getSearchQHFactory()
                    .fromQuery(query, Collections.singletonList(filter), "");
            List<InfoItem> items;
            Page next;
            if (nextPage instanceof Page) {
                ListExtractor.InfoItemsPage<InfoItem> more = SearchInfo.getMoreItems(service, handler, (Page) nextPage);
                items = more.getItems();
                next = more.getNextPage();
            } else {
                SearchInfo info = SearchInfo.getInfo(service, handler);
                items = info.getRelatedItems();
                next = info.getNextPage();
            }
            List<SongItem> songs = new ArrayList<>();
            for (InfoItem item : items) {
                SongItem song = toSong(item);
                if (song != null) songs.add(song);
            }
            return new SearchPage(songs, Page.isValid(next) ? next : null);
        } catch (Exception e) {
            throw translate(e);
        }
    }

    @Override
    public List<AudioStreamInfo> audioStreams(String videoId) throws Exception {
        try {
            StreamInfo info = StreamInfo.getInfo(service, "https://www.youtube.com/watch?v=" + videoId);
            List<AudioStreamInfo> result = new ArrayList<>();
            for (AudioStream stream : info.getAudioStreams()) {
                if (!stream.isUrl() || stream.getDeliveryMethod() != DeliveryMethod.PROGRESSIVE_HTTP) continue;
                MediaFormat format = stream.getFormat();
                AudioTrackType track = stream.getAudioTrackType();
                result.add(new AudioStreamInfo(
                        stream.getContent(),
                        format == null ? "" : format.getSuffix(),
                        stream.getAverageBitrate(),
                        track == null || track == AudioTrackType.ORIGINAL));
            }
            return result;
        } catch (Exception e) {
            throw translate(e);
        }
    }

    @Override
    public String userAgentFor(String url) {
        return YoutubeParsingHelper.isVisionOsStreamingUrl(url)
                ? YoutubeParsingHelper.getVisionOsUserAgent(null)
                : BROWSER_USER_AGENT;
    }

    private SongItem toSong(InfoItem item) {
        if (!(item instanceof StreamInfoItem)) return null;
        StreamInfoItem stream = (StreamInfoItem) item;
        String id;
        try {
            id = service.getStreamLHFactory().getId(stream.getUrl());
        } catch (Exception e) {
            return null;
        }
        String artist = stream.getUploaderName() == null ? "" : stream.getUploaderName();
        if (artist.endsWith(" - Topic")) artist = artist.substring(0, artist.length() - " - Topic".length());
        return new SongItem(id, stream.getName(), artist, stream.getDuration(), bestThumbnail(stream.getThumbnails()));
    }

    private static String bestThumbnail(List<Image> images) {
        Image best = null;
        for (Image image : images) {
            if (best == null || image.getHeight() > best.getHeight()) best = image;
        }
        if (best == null) return null;
        // Capas do YouTube Music vêm minúsculas (=w60-h60); pede uma versão grande.
        return best.getUrl().replaceAll("=w\\d+-h\\d+", "=w720-h720");
    }

    private static Exception translate(Exception e) {
        if (e instanceof ReCaptchaException) {
            return new BackendException(BackendException.Kind.CAPTCHA, "O YouTube pediu verificação (captcha)", e);
        }
        if (e instanceof AgeRestrictedContentException) {
            return new BackendException(BackendException.Kind.AGE_RESTRICTED, "Vídeo com restrição de idade", e);
        }
        if (e instanceof ContentNotAvailableException) {
            return new BackendException(BackendException.Kind.UNAVAILABLE, "Vídeo indisponível", e);
        }
        if (e instanceof IOException) return e; // erro de rede: o app trata como IOException
        return new BackendException(BackendException.Kind.OTHER, String.valueOf(e.getMessage()), e);
    }

    /** Downloader do NewPipe usando o HTTP do app. */
    private static final class ExecutorDownloader extends Downloader {
        private final HttpExecutor http;

        ExecutorDownloader(HttpExecutor http) {
            this.http = http;
        }

        @Override
        public Response execute(Request request) throws IOException, ReCaptchaException {
            java.util.Map<String, List<String>> headers = new java.util.HashMap<>(request.headers());
            if (!headers.containsKey("User-Agent")) {
                headers.put("User-Agent", Collections.singletonList(BROWSER_USER_AGENT));
            }
            HttpResult result = http.execute(request.httpMethod(), request.url(), headers, request.dataToSend());
            if (result.code == 429) {
                throw new ReCaptchaException("reCaptcha solicitado pelo YouTube", request.url());
            }
            return new Response(result.code, result.message, result.headers, result.body, result.finalUrl);
        }
    }
}
