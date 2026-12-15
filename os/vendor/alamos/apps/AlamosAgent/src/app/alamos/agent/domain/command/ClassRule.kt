package app.alamos.agent.domain.command

internal object ClassRule {
    fun computed(step: Step, label: String?): StepClass = when (step) {
        is Step.Open, is Step.Scroll, is Step.ReadValue, Step.WaitCode, Step.ReadRows, Step.ReadImages, Step.Match, Step.EachMatch, Step.Show, Step.Peek -> StepClass.READ
        is Step.Type, is Step.TypeValue, is Step.SetLevel -> StepClass.REVERSIBLE
        is Step.Press -> if (step.key == DeviceKey.ENTER) StepClass.IRREVERSIBLE else StepClass.READ
        is Step.Reach -> if (step.goal is WrittenGoal.On || step.goal is WrittenGoal.Off) StepClass.REVERSIBLE else StepClass.READ
        is Step.Tap, is Step.TapMatch, is Step.Gesture -> when {
            listOfNotNull(label, ((step as? Step.Gesture)?.motion as? Motion.Drag)?.to?.label)
                .any { CannotUndo.named(it) || OrderOrPay.named(it) } -> StepClass.IRREVERSIBLE
            step.goal is WrittenGoal.On || step.goal is WrittenGoal.Off -> StepClass.REVERSIBLE
            else -> StepClass.READ
        }
        is Step.Call ->
            if (CannotUndo.namedInIdentifier(step.function) || OrderOrPay.namedInIdentifier(step.function)) StepClass.IRREVERSIBLE
            else StepClass.REVERSIBLE
    }

    fun onTarget(step: Step, target: Element): StepClass = maxOf(step.stepClass, computed(step, target.fullLabel))
}
