--------------------------- MODULE IncidentTask ---------------------------
EXTENDS FiniteSets

CONSTANT Slots
VARIABLES phase, graded, state, goal, required, evidence
vars == <<phase, graded, state, goal, required, evidence>>
Active == {"ASSIGNED", "IN_PROGRESS", "SUBMITTED"}
Final == {"ACCEPTED", "CANCELLED"}
Used == {i \in Slots : state[i] # "ABSENT"}
Serving(g) == {i \in Used : goal[i] = g /\ state[i] # "CANCELLED"}

Init ==
  /\ phase = "ACCEPTED" /\ graded = FALSE /\ evidence = FALSE
  /\ state = [i \in Slots |-> "ABSENT"] /\ goal = [i \in Slots |-> 0]
  /\ required = {}

Grade ==
  /\ phase # "CLOSED" /\ ~graded /\ graded' = TRUE
  /\ UNCHANGED <<phase, state, goal, required, evidence>>

RecordZeroEvidence ==
  /\ phase = "ACCEPTED" /\ ~evidence /\ evidence' = TRUE
  /\ UNCHANGED <<phase, graded, state, goal, required>>

Dispatch ==
  \E batch \in SUBSET (Slots \ Used) : \E mandatory \in SUBSET batch :
    /\ batch # {} /\ phase # "CLOSED" /\ graded
    /\ phase' = "IN_PROGRESS"
    /\ state' = [i \in Slots |-> IF i \in batch THEN "ASSIGNED" ELSE state[i]]
    /\ goal' = [i \in Slots |-> IF i \in batch THEN i ELSE goal[i]]
    /\ required' = required \cup mandatory
    /\ UNCHANGED <<graded, evidence>>

ChangeTask(i, next) ==
  /\ phase = "IN_PROGRESS" /\ state' = [state EXCEPT ![i] = next]
  /\ UNCHANGED <<phase, graded, goal, required, evidence>>

Progress ==
  \E i \in Used : state[i] \in {"ASSIGNED","IN_PROGRESS"} /\ ChangeTask(i,"IN_PROGRESS")
Submit ==
  \E i \in Used : state[i] \in {"ASSIGNED","IN_PROGRESS"} /\ ChangeTask(i,"SUBMITTED")
ReturnFeedback ==
  \E i \in Used : state[i] = "SUBMITTED" /\ ChangeTask(i,"IN_PROGRESS")
AcceptTask ==
  \E i \in Used : state[i] = "SUBMITTED" /\ ChangeTask(i,"ACCEPTED")
Reassign ==
  \E i \in Used : state[i] \in Active /\ ChangeTask(i,"ASSIGNED")

\* Administrator confirms that this work is no longer required and records why.
CancelUnneeded ==
  \E i \in Used :
    /\ phase = "IN_PROGRESS" /\ state[i] \in Active
    /\ state' = [state EXCEPT ![i] = "CANCELLED"]
    /\ required' = required \ {goal[i]}
    /\ UNCHANGED <<phase, graded, goal, evidence>>

\* Retaining a required duty transfers it to a new task in the same transition.
CancelAndReplace ==
  \E i \in Used, j \in Slots \ Used :
    /\ phase = "IN_PROGRESS" /\ state[i] \in Active /\ goal[i] \in required
    /\ state' = [state EXCEPT ![i] = "CANCELLED", ![j] = "ASSIGNED"]
    /\ goal' = [goal EXCEPT ![j] = goal[i]]
    /\ UNCHANGED <<phase, graded, required, evidence>>

CloseZero ==
  /\ phase = "ACCEPTED" /\ Used = {} /\ evidence
  /\ phase' = "CLOSED" /\ UNCHANGED <<graded, state, goal, required, evidence>>

CloseHandled ==
  /\ phase = "IN_PROGRESS"
  /\ \A i \in Used : state[i] \in Final
  /\ \A g \in required : \E i \in Serving(g) : state[i] = "ACCEPTED"
  /\ phase' = "CLOSED" /\ UNCHANGED <<graded, state, goal, required, evidence>>

Done == phase = "CLOSED" /\ UNCHANGED vars
Next == Grade \/ RecordZeroEvidence \/ Dispatch \/ Progress \/ Submit \/ ReturnFeedback
        \/ AcceptTask \/ Reassign \/ CancelUnneeded \/ CancelAndReplace \/ CloseZero
        \/ CloseHandled \/ Done
Spec == Init /\ [][Next]_vars

TypeOK ==
  /\ phase \in {"ACCEPTED","IN_PROGRESS","CLOSED"} /\ graded \in BOOLEAN /\ evidence \in BOOLEAN
  /\ state \in [Slots -> (Active \cup Final \cup {"ABSENT"})]
  /\ goal \in [Slots -> (Slots \cup {0})] /\ required \subseteq Slots
  /\ \A i \in Slots : (state[i] = "ABSENT") = (goal[i] = 0)
DispatchedOnlyAfterGrade == Used # {} => graded
PhaseMatchesWork == (phase = "ACCEPTED" => Used = {}) /\ (phase = "IN_PROGRESS" => Used # {})
EveryDutyCovered == \A g \in required : Cardinality(Serving(g)) = 1
NoOpenTaskAfterClose == phase = "CLOSED" => \A i \in Used : state[i] \in Final
ClosedDutiesAccepted == phase = "CLOSED" => \A g \in required : \E i \in Serving(g) : state[i] = "ACCEPTED"
ZeroNeedsEvidence == (phase = "CLOSED" /\ Used = {}) => evidence
TerminalStep ==
  /\ (phase = "CLOSED" => phase' = "CLOSED")
  /\ \A i \in Slots : state[i] \in Final => state'[i] = state[i]
TerminalStability == [][TerminalStep]_vars
\* Reachability probes: check each separately as an invariant and expect a counterexample.
NoZeroWitness == ~(phase = "CLOSED" /\ Used = {} /\ ~graded /\ evidence)
NoTwoAcceptedWitness == ~(phase = "CLOSED" /\ required = Slots /\ \A i \in Slots : state[i] = "ACCEPTED")
NoReplacementWitness == ~(phase = "CLOSED" /\ state[1] = "CANCELLED" /\ state[2] = "ACCEPTED"
                           /\ goal[2] = goal[1] /\ goal[1] \in required)
=============================================================================
