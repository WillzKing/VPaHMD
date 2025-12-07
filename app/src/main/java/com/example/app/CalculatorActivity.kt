package com.example.app

import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import android.widget.Button
import android.widget.TextView

class CalculatorActivity : AppCompatActivity() {

    private lateinit var tvResult: TextView
    private var currentExpression = ""
    private var isResultShown = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_calculator)

        tvResult = findViewById(R.id.tvResult)

        findViewById<Button>(R.id.btnBack).setOnClickListener {
            finish()
        }

        setupNumberButtons()
        setupOperatorButtons()
        setupSpecialButtons()
    }

    private fun setupNumberButtons() {
        val numberButtons = listOf(
            R.id.btn0, R.id.btn1, R.id.btn2, R.id.btn3, R.id.btn4,
            R.id.btn5, R.id.btn6, R.id.btn7, R.id.btn8, R.id.btn9
        )

        for (buttonId in numberButtons) {
            findViewById<Button>(buttonId).setOnClickListener {
                val number = (it as Button).text.toString()
                if (isResultShown) {
                    currentExpression = number
                    isResultShown = false
                } else {
                    currentExpression += number
                }
                tvResult.text = currentExpression
            }
        }
    }

    private fun setupOperatorButtons() {
        val operatorButtons = listOf(
            R.id.btnAdd,
            R.id.btnSubtract,
            R.id.btnMultiply,
            R.id.btnDivide
        )

        for (buttonId in operatorButtons) {
            findViewById<Button>(buttonId).setOnClickListener {
                val operator = (it as Button).text.toString()

                if (currentExpression.isNotEmpty()) {
                    val lastChar = currentExpression.last()
                    if (!lastChar.isDigit() && lastChar != '.') {
                        currentExpression = currentExpression.dropLast(1)
                    }
                    currentExpression += operator
                    tvResult.text = currentExpression
                    isResultShown = false
                }
            }
        }
    }

    private fun setupSpecialButtons() {
        findViewById<Button>(R.id.btnDot).setOnClickListener {
            if (isResultShown) {
                currentExpression = "0."
                isResultShown = false
            } else if (currentExpression.isEmpty() ||
                !currentExpression.last().isDigit()) {
                currentExpression += "0."
            } else if (!currentExpression.contains('.')) {
                currentExpression += "."
            }
            tvResult.text = currentExpression
        }

        findViewById<Button>(R.id.btnClear).setOnClickListener {
            currentExpression = ""
            isResultShown = false
            tvResult.text = "0"
        }

        findViewById<Button>(R.id.btnBackspace).setOnClickListener {
            if (currentExpression.isNotEmpty()) {
                currentExpression = currentExpression.dropLast(1)
                tvResult.text = if (currentExpression.isEmpty()) "0" else currentExpression
                isResultShown = false
            }
        }

        findViewById<Button>(R.id.btnEquals).setOnClickListener {
            if (currentExpression.isNotEmpty()) {
                val result = calculateExpression(currentExpression)
                tvResult.text = result
                currentExpression = result
                isResultShown = true
            }
        }
    }

    private fun calculateExpression(expression: String): String {
        if (expression.isEmpty()) return "0"

        var num1 = ""
        var num2 = ""
        var operator = ' '
        var foundOperator = false

        for (char in expression) {
            when {
                char.isDigit() || char == '.' -> {
                    if (!foundOperator) {
                        num1 += char
                    } else {
                        num2 += char
                    }
                }
                char == '+' || char == '-' || char == '*' || char == '/' -> {
                    if (!foundOperator) {
                        operator = char
                        foundOperator = true
                    } else {
                        return "Error"
                    }
                }
            }
        }

        if (num1.isEmpty() || num2.isEmpty() || operator == ' ') {
            return expression
        }

        try {
            val number1 = num1.toDouble()
            val number2 = num2.toDouble()

            val result = when (operator) {
                '+' -> number1 + number2
                '-' -> number1 - number2
                '*' -> number1 * number2
                '/' -> {
                    if (number2 == 0.0) {
                        return "Error: Div by 0"
                    } else {
                        number1 / number2
                    }
                }
                else -> 0.0
            }

            return if (result % 1 == 0.0) {
                result.toInt().toString()
            } else {
                String.format("%.6f", result).trimEnd('0').trimEnd('.')
            }

        } catch (e: NumberFormatException) {
            return "Error"
        }
    }
}