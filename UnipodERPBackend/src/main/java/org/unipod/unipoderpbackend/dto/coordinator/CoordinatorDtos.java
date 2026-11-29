package org.unipod.unipoderpbackend.dto.coordinator;
import java.util.List;
public class CoordinatorDtos {
  public record BriefSummary(String id, String code, String title, String category, String stage, String updatedAt, String pendingAction) {}
  public record BriefList(List<BriefSummary> items) {}
  public record Assignment(String reviewerId, String reviewerName, String mode, int step, int of, String decisionStatus, String assignedAt, String dueDate) {}
  public record ReviewPanel(String mode, int requiredReviews, int completedReviews, String dueDate, List<Assignment> assignments) {}
  public record Refinement(String requestedAt, String dueDate, String requestedBy, List<String> changes, String guidance, String status) {}
  public record Outcome(String status, String reason, String projectCode) {}
  public record Brief(String id, String code, String title, String category, String stage, String summary, String purpose, String problemAddressed, String submitterName, Refinement refinement, String responsibleOfficer, String assignedSector, int documentCount, int versions, String submittedAt, String updatedAt, Outcome outcome, ReviewPanel reviewPanel) {}
  public record ReviewerDecision(String reviewerId, String reviewerName, int step, int of, String decisionStatus, String comment, String decidedAt) {}
  public record DecisionView(Brief brief, List<ReviewerDecision> reviews, boolean canRecordDecision, String lockedReason) {}
  public record BriefVersion(int version, String submittedAt, String submittedBy, String summaryOfChanges, List<String> addressedChanges, String title, String summary, String purpose, String problemAddressed, List<String> documents) {}
  public record ReviewRound(int round, int version, String mode, int requiredReviews, int completedReviews, String closedAt, List<ReviewerDecision> reviews) {}
  public record VersionsView(Brief brief, List<BriefVersion> versions, List<ReviewRound> rounds, Refinement refinement, boolean canRecordVersion, String blockedReason) {}
  public record ImprovementCase(String id, String code, String title, String submitterName, String requestedAt, String dueDate, int versions, String stage) {}
  public record ImprovementList(List<ImprovementCase> items) {}
  public record ChangesView(Brief brief, List<ReviewerDecision> reviews, Refinement refinement, List<String> suggestedChanges, boolean canRequestChanges, String blockedReason) {}
  public record ReviewerOption(String id, String name, String department) {}
  public record ReviewerPool(List<ReviewerOption> items) {}
  public record AssignReviewersRequest(List<String> reviewerIds, String mode, Integer requiredReviews, String dueDate) {}
  public record RecordDecisionRequest(String outcome, String note, String sectorId) {}
  public record ChangeRequest(List<String> requestedChanges, String note, String dueDate) {}
  public record RecordVersionRequest(String summaryOfChanges, List<String> addressedChanges) {}
}
