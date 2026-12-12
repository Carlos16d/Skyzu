// SPDX-License-Identifier: MPL-2.0
// Copyright © 2020 Skyline Team and Contributors (https://github.com/skyline-emu/)

#pragma once

#include <common/trace.h>
#include <common/spin_lock.h>
#include <common/span.h>

namespace skyline {
    template<typename Type>
    class CircularQueue {
      private:
        std::vector<u8> vector;
        std::atomic<Type *> start{reinterpret_cast<Type *>(vector.data())};
        std::atomic<Type *> end{reinterpret_cast<Type *>(vector.data())};
        SpinLock consumptionMutex;
        std::condition_variable_any consumeCondition;
        SpinLock productionMutex;
        std::condition_variable_any produceCondition;

      public:
        CircularQueue(size_t size) : vector((size + 1) * sizeof(Type)) {}

        CircularQueue(const CircularQueue &) = delete;
        CircularQueue &operator=(const CircularQueue &) = delete;

        ~CircularQueue() {
            while (start != end) {
                auto next{start.load() + 1};
                next = (next == reinterpret_cast<Type *>(vector.data() + vector.size())) ? reinterpret_cast<Type *>(vector.data()) : next;
                std::destroy_at(next);
                start = next;
            }
        }

        bool Empty() {
            return start == end;
        }

        template<typename F1, typename F2>
        [[noreturn]] void Process(F1 function, F2 preWait) {
            TRACE_EVENT_BEGIN("containers", "CircularQueue::Process");
            while (true) {
                if (start == end) {
                    std::unique_lock productionLock{productionMutex};
                    TRACE_EVENT_END("containers");
                    preWait();
                    produceCondition.wait(productionLock, [this]() { return start != end; });
                    TRACE_EVENT_BEGIN("containers", "CircularQueue::Process");
                }
                std::scoped_lock comsumptionLock{consumptionMutex};
                while (start != end) {
                    auto next{start.load() + 1};
                    next = (next == reinterpret_cast<Type *>(vector.data() + vector.size())) ? reinterpret_cast<Type *>(vector.data()) : next;
                    function(*next);
                    start = next;
                }
                consumeCondition.notify_one();
            }
        }

        Type Pop() {
            {
                std::unique_lock productionLock{productionMutex};
                produceCondition.wait(productionLock, [this]() { return start != end; });
            }
            std::scoped_lock comsumptionLock{consumptionMutex};
            auto next{start.load() + 1};
            next = (next == reinterpret_cast<Type *>(vector.data() + vector.size())) ? reinterpret_cast<Type *>(vector.data()) : next;
            Type item{std::move(*next)};
            start = next;
            consumeCondition.notify_one();
            return item;
        }

        void Push(const Type &item) {
            Type *waitNext{};
            Type *waitEnd{};
            while (true) {
                if (waitNext) {
                    std::unique_lock consumeLock{consumptionMutex};
                    consumeCondition.wait(consumeLock, [=, this]() { return waitNext != start || waitEnd != end; });
                    waitNext = nullptr;
                    waitEnd = nullptr;
                }
                std::scoped_lock lock{productionMutex};
                auto next{end.load() + 1};
                next = (next == reinterpret_cast<Type *>(vector.data() + vector.size())) ? reinterpret_cast<Type *>(vector.data()) : next;
                if (next == start) {
                    waitNext = next;
                    waitEnd = end;
                    continue;
                }
                *next = item;
                end = next;
                produceCondition.notify_one();
                break;
            }
        }

        void Push(Type &&item) {
            Type *waitNext{};
            Type *waitEnd{};
            while (true) {
                if (waitNext) {
                    std::unique_lock consumeLock{consumptionMutex};
                    consumeCondition.wait(consumeLock, [=, this]() { return waitNext != start || waitEnd != end; });
                    waitNext = nullptr;
                    waitEnd = nullptr;
                }
                std::scoped_lock lock{productionMutex};
                auto next{end.load() + 1};
                next = (next == reinterpret_cast<Type *>(vector.data() + vector.size())) ? reinterpret_cast<Type *>(vector.data()) : next;
                if (next == start) {
                    waitNext = next;
                    waitEnd = end;
                    continue;
                }
                *next = std::move(item);
                end = next;
                produceCondition.notify_one();
                break;
            }
        }

        template<typename... Args>
        void Emplace(Args &&... args) {
            Type *waitNext{};
            Type *waitEnd{};
            while (true) {
                if (waitNext) {
                    std::unique_lock consumeLock{consumptionMutex};
                    consumeCondition.wait(consumeLock, [=, this]() { return waitNext != start || waitEnd != end; });
                    waitNext = nullptr;
                    waitEnd = nullptr;
                }
                std::scoped_lock lock{productionMutex};
                auto next{end.load() + 1};
                next = (next == reinterpret_cast<Type *>(vector.data() + vector.size())) ? reinterpret_cast<Type *>(vector.data()) : next;
                if (next == start) {
                    waitNext = next;
                    waitEnd = end;
                    continue;
                }
                std::construct_at(next, std::forward<Args>(args)...);
                end = next;
                produceCondition.notify_one();
                break;
            }
        }

        void Append(span<Type> buffer) {
            for (const auto &item : buffer)
                Push(item);
        }

        template<typename TransformedType, typename Transformation>
        void AppendTranform(TransformedType &container, Transformation transformation) {
            for (const auto &item : container)
                Push(transformation(item));
        }
    };
}