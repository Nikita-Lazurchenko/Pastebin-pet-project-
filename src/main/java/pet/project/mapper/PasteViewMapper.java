package pet.project.mapper;

import org.ocpsoft.prettytime.PrettyTime;
import org.springframework.stereotype.Component;
import pet.project.database.entity.Access;
import pet.project.database.entity.Category;
import pet.project.database.entity.Expiration;
import pet.project.database.entity.Paste;
import pet.project.dto.CachedPasteDto;
import pet.project.dto.PasteViewDto;

import java.util.Locale;

@Component
public class PasteViewMapper implements Mapper<PasteViewDto, Paste>{
    private final PrettyTime prettyTime = new PrettyTime(new Locale("ru"));

    @Override
    public PasteViewDto mapFrom(Paste paste) {
        return PasteViewDto.builder()
                .hash(paste.getPasteHash())
                .category(paste.getCategory().getDisplayName())
                .tag(String.join(", ",paste.getTags()))
                .expiration(paste.getExpiration().getDescription())
                .createdAtRelative(prettyTime.format(paste.getCreatedAt()))
                .title(paste.getTitle())
                .access(paste.getAccess().getDisplayName())
                .twoFactorAuthentication(paste.getTwoFactorAuthentication())
                .views(paste.getViews().toString())
                .userId(paste.getUser().getId())
                .username(paste.getUser().getUsername())
                .build();
    }

    public PasteViewDto mapFrom(CachedPasteDto cached) {
        return PasteViewDto.builder()
                .hash(cached.pasteHash())
                .category(cached.category() != null ? Category.valueOf(cached.category()).getDisplayName() : null)
                .tag(cached.tags())
                .expiration(cached.expiration() != null ? Expiration.valueOf(cached.expiration()).getDescription() : null)
                .createdAtRelative(cached.createdAt() != null ? prettyTime.format(cached.createdAt()) : null)
                .title(cached.title())
                .access(cached.access() != null ? Access.valueOf(cached.access()).getDisplayName() : null)
                .views(cached.views() != null ? cached.views().toString() : "0")
                .userId(cached.userId())
                .username(cached.username())
                .build();
    }

}