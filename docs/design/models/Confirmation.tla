--------------------------- MODULE Confirmation ---------------------------
EXTENDS Naturals
Items == {1, 2}
VARIABLES selection, version, draftVersion, signed, authorized, qualified, created, writes
vars == <<selection, version, draftVersion, signed, authorized, qualified, created, writes>>
Reviewed == [items |-> selection, rev |-> draftVersion]
Init ==
  /\ selection = Items /\ version = 0 /\ draftVersion = 0
  /\ signed = [items |-> {}, rev |-> 0] /\ authorized = TRUE /\ qualified = Items
  /\ created = {} /\ writes = 0

\* One reviewed action and target. version abstracts a material target or key-clause change.
ChangeBasis ==
  /\ writes = 0 /\ version = 0 /\ version' = 1
  /\ UNCHANGED <<selection, draftVersion, signed, authorized, qualified, created, writes>>
RefreshDraft ==
  /\ writes = 0 /\ draftVersion # version /\ draftVersion' = version
  /\ UNCHANGED <<selection, version, signed, authorized, qualified, created, writes>>
EditSelection ==
  \E i \in selection :
    /\ writes = 0 /\ selection = Items /\ selection' = {i}
    /\ UNCHANGED <<version, draftVersion, signed, authorized, qualified, created, writes>>
Confirm ==
  /\ writes = 0 /\ authorized /\ draftVersion = version /\ signed # Reviewed
  /\ signed' = Reviewed
  /\ UNCHANGED <<selection, version, draftVersion, authorized, qualified, created, writes>>
LoseScope ==
  /\ writes = 0 /\ authorized /\ authorized' = FALSE
  /\ UNCHANGED <<selection, version, draftVersion, signed, qualified, created, writes>>
LoseAssignee ==
  /\ writes = 0 /\ qualified = Items /\ qualified' = {1}
  /\ UNCHANGED <<selection, version, draftVersion, signed, authorized, created, writes>>

Allowed == authorized /\ signed = Reviewed /\ signed.rev = version /\ selection \subseteq qualified
Execute ==
  /\ writes = 0 /\ Allowed
  /\ created' = selection /\ writes' = writes + 1
  /\ UNCHANGED <<selection, version, draftVersion, signed, authorized, qualified>>
Rejected == writes = 0 /\ ~Allowed /\ UNCHANGED vars
Replay == writes = 1 /\ UNCHANGED vars
Next == ChangeBasis \/ RefreshDraft \/ EditSelection \/ Confirm \/ LoseScope
        \/ LoseAssignee \/ Execute \/ Rejected \/ Replay
Spec == Init /\ [][Next]_vars
TypeOK ==
  /\ selection \in (SUBSET Items) \ {{}} /\ version \in 0..1 /\ draftVersion \in 0..version
  /\ signed \in [items : SUBSET Items, rev : 0..1]
  /\ authorized \in BOOLEAN /\ qualified \in {Items,{1}} /\ created \subseteq Items /\ writes \in Nat
AtMostOneEffect == writes <= 1
WholeBatch == (writes = 0 /\ created = {}) \/ (writes = 1 /\ created = signed.items /\ created = selection)
FreshAtExecution == writes = 1 => signed.rev = version /\ draftVersion = version
QualifiedAtExecution == writes = 1 => authorized /\ created \subseteq qualified /\ signed.items # {}
ReceiptStable == [][writes = 1 => UNCHANGED <<created, writes, signed>>]_vars
\* These are reachability probes, not safety requirements.
NoStaleSignedWitness == ~(signed.items = Items /\ signed.rev # version /\ created = {})
NoBlockedBatchWitness == ~(signed = Reviewed /\ selection = Items /\ qualified = {1} /\ created = {})
NoSubsetExecutionWitness == ~(writes = 1 /\ created = {1} /\ qualified = {1})
=============================================================================
