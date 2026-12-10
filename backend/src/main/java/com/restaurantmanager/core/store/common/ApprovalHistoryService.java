package com.restaurantmanager.core.store.common;

import com.restaurantmanager.core.user.UserEntity;
import com.restaurantmanager.core.user.UserRepository;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class ApprovalHistoryService {
    private final StoreApprovalRepository repository;
    private final UserRepository userRepository;

    public ApprovalHistoryService(StoreApprovalRepository repository, UserRepository userRepository) {
        this.repository = repository;
        this.userRepository = userRepository;
    }

    public void record(String documentType, UUID documentId, String action, UUID actorId, String comment) {
        StoreApprovalEntity step = new StoreApprovalEntity();
        step.setDocumentType(documentType);
        step.setDocumentId(documentId);
        step.setAction(action);
        step.setActorUserId(actorId);
        step.setComment(comment == null || comment.isBlank() ? null : comment.trim());
        repository.save(step);
    }

    public List<Step> history(String documentType, UUID documentId) {
        List<StoreApprovalEntity> steps = repository.findByDocumentTypeAndDocumentIdOrderByCreatedAtAsc(documentType, documentId);
        Map<UUID, String> names = userRepository.findAllById(steps.stream().map(StoreApprovalEntity::getActorUserId)
                        .filter(java.util.Objects::nonNull).collect(Collectors.toSet())).stream()
                .collect(Collectors.toMap(UserEntity::getId, UserEntity::getName));
        return steps.stream().map(s -> new Step(s.getAction(), s.getActorUserId(), names.get(s.getActorUserId()), s.getComment(), s.getCreatedAt())).toList();
    }

    public record Step(String action, UUID actorId, String actorName, String comment, Instant at) {}
}
