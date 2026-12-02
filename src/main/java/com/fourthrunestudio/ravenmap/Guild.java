package com.fourthrunestudio.ravenmap;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.List;

record Guild(String id, String name, String leader, List<String> members) {
    static final Codec<Guild> CODEC = RecordCodecBuilder.create(instance -> instance.group(
        Codec.STRING.fieldOf("id").forGetter(Guild::id),
        Codec.STRING.fieldOf("name").forGetter(Guild::name),
        Codec.STRING.fieldOf("leader").forGetter(Guild::leader),
        Codec.STRING.listOf().fieldOf("members").forGetter(Guild::members)
    ).apply(instance, Guild::new));

    Guild {
        members = new ArrayList<>(members);
    }
}
