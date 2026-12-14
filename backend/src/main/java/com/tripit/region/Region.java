package com.tripit.region;

import java.util.List;

/**
 * 지역 코드(products.region과 같은 값), 이름, 별칭, 인접 지역.
 */
public record Region(String code, String name, List<String> aliases, List<String> neighbors) {

    public Region {
        aliases = aliases == null ? List.of() : List.copyOf(aliases);
        neighbors = neighbors == null ? List.of() : List.copyOf(neighbors);
    }
}
