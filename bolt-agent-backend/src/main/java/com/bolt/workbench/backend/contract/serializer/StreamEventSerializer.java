package com.bolt.workbench.backend.contract.serializer;

import com.bolt.workbench.backend.contract.dto.stream.StreamEventDto;

public interface StreamEventSerializer {

    String serialize(StreamEventDto event);
}
