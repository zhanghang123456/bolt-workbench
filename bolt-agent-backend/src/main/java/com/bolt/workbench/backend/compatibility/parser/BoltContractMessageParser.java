package com.bolt.workbench.backend.compatibility.parser;

import com.bolt.workbench.backend.common.dto.ModelSelectionDto;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

@Component
public class BoltContractMessageParser {

    private static final Pattern MODEL_PATTERN = Pattern.compile("^\\[Model: (.*?)\\]\\n\\n");
    private static final Pattern PROVIDER_PATTERN = Pattern.compile("\\[Provider: (.*?)\\]\\n\\n");

    public ModelSelectionDto parse(String messageContent) {
        if (messageContent == null || messageContent.isBlank()) {
            return new ModelSelectionDto();
        }

        Matcher modelMatcher = MODEL_PATTERN.matcher(messageContent);
        Matcher providerMatcher = PROVIDER_PATTERN.matcher(messageContent);

        String model = modelMatcher.find() ? modelMatcher.group(1) : null;
        String provider = providerMatcher.find() ? providerMatcher.group(1) : null;

        return new ModelSelectionDto(provider, model);
    }

    public String stripPrefixes(String messageContent) {
        if (messageContent == null || messageContent.isBlank()) {
            return messageContent;
        }

        String stripped = MODEL_PATTERN.matcher(messageContent).replaceFirst("");
        stripped = PROVIDER_PATTERN.matcher(stripped).replaceFirst("");
        return stripped;
    }
}
