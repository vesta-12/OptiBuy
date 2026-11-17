package kz.optibuy.catalog.imports;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** A column of the file as the user sees it: its place, its header and a few values. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ColumnInfo(int index, String header, List<String> samples) {

    public ColumnInfo {
        samples = List.copyOf(samples);
    }
}
