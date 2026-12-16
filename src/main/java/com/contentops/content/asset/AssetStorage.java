package com.contentops.content.asset;

import java.net.URL;
import java.time.Instant;

/**
 * 파일 저장소 경계(MinIO/S3). 앱은 파일 바이트를 받지 않고 "업로드해도 되는 URL"만 발급한다 —
 * 큰 파일이 api 파드의 메모리·대역폭을 거치지 않고 클라이언트에서 저장소로 바로 간다.
 */
public interface AssetStorage {

    /**
     * 서명된 PUT URL. 서명 계산은 로컬에서만 일어나고 네트워크 호출은 없다.
     * contentType·bytes 를 서명에 넣어, 신고와 다른 타입·크기로 올리면 저장소가 거부하게 한다.
     */
    PresignedUpload presignPut(String key, String contentType, long bytes);

    /** 저장소에 객체가 실제로 있는지(크기). 없으면 -1. 업로드 검증용. */
    long objectSize(String key);

    record PresignedUpload(URL url, Instant expiresAt) {
    }
}
