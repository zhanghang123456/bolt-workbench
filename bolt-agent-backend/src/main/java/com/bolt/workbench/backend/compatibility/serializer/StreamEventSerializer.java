package com.bolt.workbench.backend.compatibility.serializer;

import com.bolt.workbench.backend.compatibility.dto.stream.StreamEventDto;

public interface StreamEventSerializer {

    String serialize(StreamEventDto event);
}
