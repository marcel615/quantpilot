FROM python:3.12-slim
WORKDIR /app
COPY requirements.txt ./
RUN python -m pip install --no-cache-dir -r requirements.txt
COPY analysis_demo.py ./
COPY analysis_service/ analysis_service/
COPY conditions/ conditions/
COPY downside/ downside/
COPY holdings_performance/ holdings_performance/
COPY market_data/ market_data/
COPY portfolio_backtest/ portfolio_backtest/
COPY portfolio_comparison/ portfolio_comparison/
COPY portfolio_followup/ portfolio_followup/
COPY portfolio_recommendations/ portfolio_recommendations/
COPY portfolio_risk/ portfolio_risk/
CMD ["python", "-m", "analysis_demo", "--host", "0.0.0.0"]
