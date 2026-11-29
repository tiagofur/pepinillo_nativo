// ConditionalAnimation.swift
// Pepinillo — Deep Work Companion for Apple

import SwiftUI

// MARK: - Conditional Animation Modifier

struct ConditionalAnimationModifier<V: Equatable>: ViewModifier {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    let animation: Animation
    let value: V

    func body(content: Content) -> some View {
        content.animation(reduceMotion ? nil : animation, value: value)
    }
}

extension View {
    /// Applies the given animation only when Reduce Motion is disabled.
    func conditionalAnimation<V: Equatable>(_ animation: Animation, value: V) -> some View {
        modifier(ConditionalAnimationModifier(animation: animation, value: value))
    }
}

// MARK: - Conditional Transition Modifier
//
// Reduce Motion policy (#1037): displacement/scale/asymmetric transitions
// degrade to a plain crossfade; the full transition runs otherwise. Transitions
// that are already `.opacity` need no wrapper — they are the Reduce Motion
// target. The transition only executes when the state change runs inside an
// animated transaction (`conditionalAnimation`, `withAnimation`).

struct ConditionalTransitionModifier: ViewModifier {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    let transition: AnyTransition

    func body(content: Content) -> some View {
        content.transition(reduceMotion ? .opacity : transition)
    }
}

extension View {
    /// Applies the given transition, falling back to a crossfade when Reduce
    /// Motion is enabled.
    func conditionalTransition(_ transition: AnyTransition) -> some View {
        modifier(ConditionalTransitionModifier(transition: transition))
    }
}

