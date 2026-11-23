package com.reisarthurdev.karaokez.ytapi;

import java.util.List;

/**
 * O que o app precisa do YouTube. Implementado pelo plugin (NewPipeExtractor), que é carregado
 * em tempo de execução para poder ser atualizado sem reinstalar o app.
 *
 * <p>Regra de compatibilidade: mudou alguma assinatura aqui, incremente {@link #API_VERSION};
 * o app recusa plugins de outra versão.
 */
public interface YouTubeBackend {
    int API_VERSION = 1;

    /** Versão do contrato que o plugin implementa (deve ser igual a {@link #API_VERSION}). */
    int apiVersion();

    /** Versão do NewPipeExtractor dentro do plugin, ex.: "v0.27.1". */
    String extractorVersion();

    void init(HttpExecutor http, String language, String country);

    /**
     * @param musicSongs true = YouTube Music (músicas); false = vídeos do YouTube.
     * @param nextPage   null para a primeira página, ou o {@link SearchPage#nextPage} anterior.
     */
    SearchPage search(String query, boolean musicSongs, Object nextPage) throws Exception;

    /** Streams de áudio progressivos do vídeo (sem ordenação garantida). */
    List<AudioStreamInfo> audioStreams(String videoId) throws Exception;

    /** User-Agent que o YouTube exige para baixar essa URL de stream. */
    String userAgentFor(String url);
}
